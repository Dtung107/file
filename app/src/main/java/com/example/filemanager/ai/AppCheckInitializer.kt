package com.example.filemanager.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RUNTIME_META_PREFS = "appcheck_runtime_meta"
private const val KEY_INTENT_DEBUG_TOKEN_SEEDED = "intent_debug_token_seeded"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

enum class AppCheckProviderMode {
    NONE,
    DEBUG_INTENT_TOKEN,
    DEBUG_FALLBACK_NO_SITE_KEY,
    RECAPTCHA_ENTERPRISE
}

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
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before DebugAppCheckProviderFactory reads the secret.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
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
