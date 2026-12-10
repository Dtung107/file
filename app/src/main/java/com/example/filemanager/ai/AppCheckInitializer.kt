package com.example.filemanager.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RUNTIME_META_PREFS = "appcheck_runtime_meta"
private const val KEY_INTENT_DEBUG_TOKEN_SEEDED = "intent_debug_token_seeded"
private const val KEY_MANUAL_DEBUG_TOKEN = "manual_debug_token"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
internal const val EXPECTED_PROJECT_DEBUG_SHA1 = "18:2E:77:D7:F3:68:96:1F:98:37:07:E4:A4:8C:32:48:33:00:90:26"

enum class AppCheckProviderMode {
    NONE,
    DEBUG_INTENT_TOKEN,
    DEBUG_MANUAL_TOKEN,
    DEBUG_FALLBACK_NO_SITE_KEY,
    RECAPTCHA_ENTERPRISE
}

data class AppCheckDiagnosticResult(
    val isSuccess: Boolean,
    val providerMode: AppCheckProviderMode,
    val apkSha1: String,
    val expectedSha1: String = EXPECTED_PROJECT_DEBUG_SHA1,
    val sha1MatchesProject: Boolean = apkSha1.equals(EXPECTED_PROJECT_DEBUG_SHA1, ignoreCase = true),
    val errorDetail: String? = null,
    val tokenLength: Int = 0
)

@Volatile
var activeAppCheckProviderMode: AppCheckProviderMode = AppCheckProviderMode.NONE
    private set

fun configureAppCheck(context: Context, intent: Intent?) {
    val appContext = context.applicationContext ?: context
    try {
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            activeAppCheckProviderMode = AppCheckProviderMode.NONE
            Log.w(TAG, "FirebaseApp is not initialized (missing google-services.json); skipping App Check.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val metaPrefs = appContext.getSharedPreferences(RUNTIME_META_PREFS, Context.MODE_PRIVATE)

            if (!debugToken.isNullOrEmpty()) {
                persistDebugSecretSynchronously(appContext, debugToken)
                metaPrefs.edit()
                    .putBoolean(KEY_INTENT_DEBUG_TOKEN_SEEDED, true)
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                activeAppCheckProviderMode = AppCheckProviderMode.DEBUG_INTENT_TOKEN
                Log.d(TAG, "App Check debug secret configured from Intent extra; DebugAppCheckProviderFactory installed.")
                return
            }

            if (metaPrefs.getBoolean(KEY_INTENT_DEBUG_TOKEN_SEEDED, false)) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                activeAppCheckProviderMode = AppCheckProviderMode.DEBUG_INTENT_TOKEN
                Log.d(TAG, "DebugAppCheckProviderFactory installed using previously seeded Intent debug secret.")
                return
            }

            val manualDebugToken = metaPrefs.getString(KEY_MANUAL_DEBUG_TOKEN, null)?.trim()
            if (!manualDebugToken.isNullOrEmpty()) {
                persistDebugSecretSynchronously(appContext, manualDebugToken)
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                activeAppCheckProviderMode = AppCheckProviderMode.DEBUG_MANUAL_TOKEN
                Log.d(TAG, "DebugAppCheckProviderFactory installed using user-configured manual debug token.")
                return
            }

            // Standalone debug APKs (e.g. built via CI ./gradlew assembleDebug) run without
            // an emulator Intent debug secret. Install reCAPTCHA Enterprise when configured so
            // physical devices receive a valid Firebase App Check token instead of an unregistered UUID.
            if (installRecaptchaProviderIfConfigured(appContext)) {
                activeAppCheckProviderMode = AppCheckProviderMode.RECAPTCHA_ENTERPRISE
                return
            }

            Log.w(TAG, "No debug token in Intent and no recaptcha_site_key; falling back to DebugAppCheckProviderFactory.")
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            activeAppCheckProviderMode = AppCheckProviderMode.DEBUG_FALLBACK_NO_SITE_KEY
        } else {
            if (installRecaptchaProviderIfConfigured(appContext)) {
                activeAppCheckProviderMode = AppCheckProviderMode.RECAPTCHA_ENTERPRISE
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun persistDebugSecretSynchronously(appContext: Context, secret: String) {
    val persistenceKey = FirebaseApp.getInstance().persistenceKey
    val prefs = appContext.getSharedPreferences(
        "$DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE
    )
    // Synchronous commit() is required before DebugAppCheckProviderFactory reads the secret.
    prefs.edit()
        .putString(DEBUG_SECRET_KEY, secret)
        .commit()
}

fun getSavedManualDebugToken(context: Context): String {
    val appContext = context.applicationContext ?: context
    val metaPrefs = appContext.getSharedPreferences(RUNTIME_META_PREFS, Context.MODE_PRIVATE)
    return metaPrefs.getString(KEY_MANUAL_DEBUG_TOKEN, "").orEmpty()
}

fun generateOrReadLocalDebugUuid(context: Context): String {
    val appContext = context.applicationContext ?: context
    if (FirebaseApp.getApps(appContext).isEmpty()) {
        FirebaseApp.initializeApp(appContext)
    }
    val existingManual = getSavedManualDebugToken(appContext).trim()
    if (existingManual.isNotEmpty()) return existingManual

    if (FirebaseApp.getApps(appContext).isNotEmpty()) {
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val prefs = appContext.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val existing = prefs.getString(DEBUG_SECRET_KEY, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
    }
    return UUID.randomUUID().toString()
}

fun saveManualDebugToken(context: Context, rawToken: String): Boolean {
    val cleanToken = rawToken.trim()
    if (cleanToken.isBlank()) return false
    val appContext = context.applicationContext ?: context
    if (FirebaseApp.getApps(appContext).isEmpty()) {
        FirebaseApp.initializeApp(appContext)
    }
    if (FirebaseApp.getApps(appContext).isEmpty()) return false

    persistDebugSecretSynchronously(appContext, cleanToken)
    appContext.getSharedPreferences(RUNTIME_META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_MANUAL_DEBUG_TOKEN, cleanToken)
        .commit()

    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        DebugAppCheckProviderFactory.getInstance()
    )
    activeAppCheckProviderMode = AppCheckProviderMode.DEBUG_MANUAL_TOKEN
    return true
}

fun clearManualDebugTokenAndUseRecaptcha(context: Context): Boolean {
    val appContext = context.applicationContext ?: context
    appContext.getSharedPreferences(RUNTIME_META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_MANUAL_DEBUG_TOKEN)
        .commit()
    if (FirebaseApp.getApps(appContext).isEmpty()) {
        FirebaseApp.initializeApp(appContext)
    }
    if (FirebaseApp.getApps(appContext).isEmpty()) return false

    return if (installRecaptchaProviderIfConfigured(appContext)) {
        activeAppCheckProviderMode = AppCheckProviderMode.RECAPTCHA_ENTERPRISE
        true
    } else {
        false
    }
}

fun getApkSigningSha1(context: Context): String {
    return try {
        val appContext = context.applicationContext ?: context
        val pm = appContext.packageManager
        val signatureBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                ?: info.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(appContext.packageName, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        }
        if (signatureBytes == null) return "Không xác định"
        val digest = MessageDigest.getInstance("SHA-1").digest(signatureBytes)
        digest.joinToString(":") { "%02X".format(it) }
    } catch (_: Exception) {
        "Không xác định"
    }
}

suspend fun runAppCheckSelfTest(
    context: Context,
    forceRefresh: Boolean = false
): AppCheckDiagnosticResult {
    val appContext = context.applicationContext ?: context
    val sha1 = getApkSigningSha1(appContext)

    if (FirebaseApp.getApps(appContext).isEmpty()) {
        FirebaseApp.initializeApp(appContext)
    }
    if (FirebaseApp.getApps(appContext).isEmpty()) {
        return AppCheckDiagnosticResult(
            isSuccess = false,
            providerMode = AppCheckProviderMode.NONE,
            apkSha1 = sha1,
            errorDetail = "FirebaseApp chưa được khởi tạo (thiếu google-services.json)."
        )
    }
    if (activeAppCheckProviderMode == AppCheckProviderMode.NONE) {
        configureAppCheck(appContext, null)
    }

    return suspendCancellableCoroutine { cont ->
        try {
            FirebaseAppCheck.getInstance()
                .getAppCheckToken(forceRefresh)
                .addOnCompleteListener { task ->
                    if (!cont.isActive) return@addOnCompleteListener
                    if (task.isSuccessful) {
                        val token = task.result?.token.orEmpty()
                        cont.resume(
                            AppCheckDiagnosticResult(
                                isSuccess = token.isNotBlank(),
                                providerMode = activeAppCheckProviderMode,
                                apkSha1 = sha1,
                                tokenLength = token.length,
                                errorDetail = if (token.isBlank()) "App Check trả về token rỗng." else null
                            )
                        )
                    } else {
                        val err = task.exception
                        val detail = buildString {
                            append(err?.javaClass?.simpleName ?: "AppCheckException")
                            val msg = err?.message?.takeIf { it.isNotBlank() }
                            if (msg != null) {
                                append(": ")
                                append(msg)
                            }
                            val causeMsg = err?.cause?.message?.takeIf { it.isNotBlank() && it != msg }
                            if (causeMsg != null) {
                                append(" (")
                                append(err.cause?.javaClass?.simpleName)
                                append(": ")
                                append(causeMsg)
                                append(")")
                            }
                        }
                        cont.resume(
                            AppCheckDiagnosticResult(
                                isSuccess = false,
                                providerMode = activeAppCheckProviderMode,
                                apkSha1 = sha1,
                                errorDetail = detail
                            )
                        )
                    }
                }
        } catch (e: Exception) {
            if (cont.isActive) {
                cont.resume(
                    AppCheckDiagnosticResult(
                        isSuccess = false,
                        providerMode = activeAppCheckProviderMode,
                        apkSha1 = sha1,
                        errorDetail = "${e.javaClass.simpleName}: ${e.message ?: "Unknown error"}"
                    )
                )
            }
        }
    }
}

private fun installRecaptchaProviderIfConfigured(context: Context): Boolean {
    val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return false
    }
    val siteKey = context.getString(resId)
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return false
    }
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    return true
}
