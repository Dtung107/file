package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_releaseHome_showsCleanNavigation_andHidesRemovedFeatures() {
        composeRule.onNodeWithTag("home_orientation_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_internal_storage_card").assertIsDisplayed()

        // Bottom bar keeps only Trang chu and Tep
        composeRule.onNodeWithTag("bottom_nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_files").assertIsDisplayed()

        // Removed dev/AI/auth and streamlined home quick-category tiles must not appear
        composeRule.onNodeWithText("Công cụ").assertDoesNotExist()
        composeRule.onNodeWithText("Mã nguồn").assertDoesNotExist()
        composeRule.onNodeWithText("Đăng nhập Google").assertDoesNotExist()
        composeRule.onNodeWithText("Đẩy lên GitHub & Tạo .APK").assertDoesNotExist()
        composeRule.onNodeWithText("Trợ lý AI Gemini").assertDoesNotExist()
        composeRule.onNodeWithText("DANH MỤC TỆP NHANH").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_downloads").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_apk").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_archives").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_docs").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_gamedata").assertDoesNotExist()
        composeRule.onNodeWithTag("home_cat_db").assertDoesNotExist()

        // Navigate to Files screen -> verify default startup button is gone & top-left menu goes straight to Home
        composeRule.onNodeWithTag("bottom_nav_files").performClick()
        composeRule.onNodeWithTag("set_default_startup_folder_button").assertDoesNotExist()
        composeRule.onNodeWithTag("explorer_home_menu_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("home_internal_storage_card").assertIsDisplayed()

        // Verify multi-window utility card is present on Home
        composeRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_new_window_card"))
        composeRule.onNodeWithTag("home_new_window_card").assertIsDisplayed()
        composeRule.onNodeWithText("Mở cửa sổ mới (2 ứng dụng độc lập)").assertIsDisplayed()

        // Scroll LazyColumn to Analyzer card and verify it opens cleanly without Gemini
        composeRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_storage_analyzer_card"))
        composeRule.onNodeWithTag("home_storage_analyzer_card")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText("Phân tích bộ nhớ").assertIsDisplayed()
        composeRule.onNodeWithText("Trợ lý AI Gemini").assertDoesNotExist()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(controller.get())
        controller.pause().stop().destroy()
    }
}
