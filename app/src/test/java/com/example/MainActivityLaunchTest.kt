package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.example.filemanager.ai.configureAppCheck
import com.example.filemanager.extensions.GoogleAuthManager
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_rendersHomeScreen_andSurvivesUninitializedFirebase() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        // Verify HomeScreen renders top interactive controls cleanly
        composeRule.onNodeWithTag("home_orientation_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        assertNotNull(GoogleAuthManager.authState.value)

        // Delete any default FirebaseApp and re-launch a fresh MainActivity instance
        // to simulate an APK built in CI without google-services.json.
        FirebaseApp.getApps(context).toList().forEach { app ->
            runCatching { app.delete() }
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(controller.get())

        configureAppCheck(context, null)
        GoogleAuthManager.ensureInitialized(context)
        GoogleAuthManager.signInWithGoogle(context)
        GoogleAuthManager.dismissError()
    }
}
