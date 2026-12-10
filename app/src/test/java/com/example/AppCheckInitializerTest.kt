package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.filemanager.ai.AppCheckProviderMode
import com.example.filemanager.ai.activeAppCheckProviderMode
import com.example.filemanager.ai.clearManualDebugTokenAndUseRecaptcha
import com.example.filemanager.ai.configureAppCheck
import com.example.filemanager.ai.getSavedManualDebugToken
import com.example.filemanager.ai.saveManualDebugToken
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppCheckInitializerTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("appcheck_runtime_meta", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `standalone launch without intent debug token selects reCAPTCHA Enterprise`() {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        configureAppCheck(context, Intent())
        assertEquals(AppCheckProviderMode.RECAPTCHA_ENTERPRISE, activeAppCheckProviderMode)
    }

    @Test
    fun `intent debug token is persisted synchronously and enables debug provider`() {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val intent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "emulator-secret-123")
        configureAppCheck(context, intent)

        assertEquals(AppCheckProviderMode.DEBUG_INTENT_TOKEN, activeAppCheckProviderMode)

        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.$persistenceKey",
            Context.MODE_PRIVATE
        )
        assertEquals(
            "emulator-secret-123",
            prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
        )

        // Subsequent window/activity launch without the intent extra stays on debug intent mode.
        configureAppCheck(context, null)
        assertEquals(AppCheckProviderMode.DEBUG_INTENT_TOKEN, activeAppCheckProviderMode)
    }

    @Test
    fun `manual debug token persists synchronously and can switch back to reCAPTCHA Enterprise`() {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        assertTrue(saveManualDebugToken(context, "manual-uuid-token-456"))
        assertEquals("manual-uuid-token-456", getSavedManualDebugToken(context))
        assertEquals(AppCheckProviderMode.DEBUG_MANUAL_TOKEN, activeAppCheckProviderMode)

        // Re-initializing without intent extra respects the saved manual debug token
        configureAppCheck(context, null)
        assertEquals(AppCheckProviderMode.DEBUG_MANUAL_TOKEN, activeAppCheckProviderMode)

        // Switching back clears manual token and restores reCAPTCHA Enterprise
        assertTrue(clearManualDebugTokenAndUseRecaptcha(context))
        assertEquals("", getSavedManualDebugToken(context))
        assertEquals(AppCheckProviderMode.RECAPTCHA_ENTERPRISE, activeAppCheckProviderMode)
    }
}
