package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.filemanager.model.FileType
import com.example.filemanager.ui.analyzer.ActiveToolView
import com.example.filemanager.ui.analyzer.AnalyzerScreen
import com.example.filemanager.ui.analyzer.formatMemoryGuidePath
import com.example.filemanager.ui.analyzer.scanStorageDirectory
import com.example.filemanager.utils.FileUtils
import com.example.filemanager.viewmodel.MainViewModel
import com.example.filemanager.viewmodel.ScreenDestination
import com.example.ui.theme.FileManagerProTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StorageAnalyzerViewTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun scanStorageDirectory_groupsCategoriesAndBuildsMemoryPathGuidance() {
        val tempRoot = Files.createTempDirectory("fm_analyzer_test").toFile()
        try {
            val cameraDir = File(tempRoot, "DCIM/Camera").apply { mkdirs() }
            val photo1 = File(cameraDir, "sunset.jpg").apply { writeBytes(ByteArray(2048)) }
            val photo2 = File(cameraDir, "portrait.png").apply { writeBytes(ByteArray(1024)) }
            val dlDir = File(tempRoot, "Download").apply { mkdirs() }
            File(dlDir, "installer.apk").apply { writeBytes(ByteArray(4096)) }

            val snapshot = scanStorageDirectory(tempRoot)
            assertEquals(3, snapshot.totalFiles)
            assertEquals(7168L, snapshot.totalBytes)

            val apkSummary = snapshot.categories.first { it.meta.type == FileType.APK }
            assertEquals(1, apkSummary.files.size)
            assertEquals(4096L, apkSummary.totalBytes)

            val imageSummary = snapshot.categories.first { it.meta.type == FileType.IMAGE }
            assertEquals(2, imageSummary.files.size)
            assertEquals("sunset.jpg", imageSummary.files.first().file.name)
            assertEquals("DCIM/Camera", imageSummary.files.first().relativeFolderLabel)
            assertTrue(imageSummary.files.first().memoryGuideBreadcrumbs.contains("DCIM › Camera"))

            val (rel, guide) = formatMemoryGuidePath(tempRoot, photo1)
            assertEquals("DCIM/Camera", rel)
            assertTrue(guide.endsWith("DCIM › Camera"))
            assertTrue(photo2.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun analyzerScreen_imageGrid_showsOnlyThumbnailsAndHidesDetailsInThreeDotMenu() {
        val tempRoot = Files.createTempDirectory("fm_analyzer_ui_test").toFile()
        try {
            val cameraDir = File(tempRoot, "DCIM/Camera").apply { mkdirs() }
            val photo = File(cameraDir, "vacation_pic.jpg").apply { writeBytes(ByteArray(1536)) }
            var openedFile: File? = null
            var openedFolder: File? = null

            composeRule.setContent {
                FileManagerProTheme {
                    AnalyzerScreen(
                        currentDirectory = tempRoot,
                        onBack = {},
                        onOpenHexViewer = {},
                        onOpenFile = { openedFile = it },
                        onOpenFolderInExplorer = { openedFolder = it }
                    )
                }
            }

            // Open Storage Analyzer sub-view
            composeRule.onNodeWithText("Phân tích bộ nhớ").performClick()
            composeRule.waitUntil(5_000) {
                runCatching {
                    composeRule.onNodeWithTag("storage_category_image").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }

            // Tap IMAGE card -> displays thumbnail tile ONLY; path & actions stay hidden inside 3-dot menu
            composeRule.onNodeWithTag("storage_category_image").performClick()
            composeRule.onNodeWithText("Hình ảnh (IMAGE)").assertIsDisplayed()
            composeRule.onNodeWithTag("storage_category_files_list")
                .performScrollToNode(hasTestTag("analyzer_image_tile_vacation_pic.jpg"))
            composeRule.onNodeWithTag("analyzer_image_tile_vacation_pic.jpg").assertIsDisplayed()

            composeRule.onNodeWithText("Đường dẫn: ${photo.absolutePath}").assertDoesNotExist()
            composeRule.onNodeWithText("Mở tệp").assertDoesNotExist()
            composeRule.onNodeWithText("Mở thư mục").assertDoesNotExist()

            // Open 3-dot menu on thumbnail -> reveals path info + Open file + Open folder
            composeRule.onNodeWithTag("analyzer_item_more_vacation_pic.jpg").performClick()
            composeRule.onNodeWithText("Đường dẫn: ${photo.absolutePath}").assertIsDisplayed()
            composeRule.onNodeWithText("Mở tệp").assertIsDisplayed().performClick()
            assertEquals(photo.absolutePath, openedFile?.absolutePath)

            // Open 3-dot menu again -> tap Mở thư mục
            composeRule.onNodeWithTag("analyzer_item_more_vacation_pic.jpg").performClick()
            composeRule.onNodeWithText("Mở thư mục").assertIsDisplayed().performClick()
            assertEquals(cameraDir.absolutePath, openedFolder?.absolutePath)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun analyzerScreen_otherCategory_hidesPathAndActionsInThreeDotMenu() {
        val tempRoot = Files.createTempDirectory("fm_analyzer_apk_test").toFile()
        try {
            val dlDir = File(tempRoot, "Download").apply { mkdirs() }
            val apk = File(dlDir, "installer.apk").apply { writeBytes(ByteArray(4096)) }
            var openedFolder: File? = null

            composeRule.setContent {
                FileManagerProTheme {
                    AnalyzerScreen(
                        currentDirectory = tempRoot,
                        onBack = {},
                        onOpenHexViewer = {},
                        onOpenFile = {},
                        onOpenFolderInExplorer = { openedFolder = it }
                    )
                }
            }

            composeRule.onNodeWithText("Phân tích bộ nhớ").performClick()
            composeRule.waitUntil(5_000) {
                runCatching {
                    composeRule.onNodeWithTag("storage_category_apk").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }

            composeRule.onNodeWithTag("storage_category_apk").performClick()
            composeRule.onNodeWithText("Gói cài đặt APK (APK)").assertIsDisplayed()
            composeRule.onNodeWithText("installer.apk").assertIsDisplayed()

            // Path & actions are hidden in 3-dot menu for non-image categories as well
            composeRule.onNodeWithText("Đường dẫn: ${apk.absolutePath}").assertDoesNotExist()
            composeRule.onNodeWithText("Mở tệp").assertDoesNotExist()
            composeRule.onNodeWithText("Mở thư mục").assertDoesNotExist()

            composeRule.onNodeWithTag("analyzer_item_more_installer.apk").performClick()
            composeRule.onNodeWithText("Đường dẫn: ${apk.absolutePath}").assertIsDisplayed()
            composeRule.onNodeWithText("Mở thư mục").assertIsDisplayed().performClick()
            assertEquals(dlDir.absolutePath, openedFolder?.absolutePath)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun mainViewModel_backFromViewer_preservesAnalyzerCategory() {
        val tempRoot = Files.createTempDirectory("fm_analyzer_nav_test").toFile()
        try {
            val cameraDir = File(tempRoot, "DCIM/Camera").apply { mkdirs() }
            val photo = File(cameraDir, "shot.jpg").apply { writeBytes(ByteArray(512)) }
            val app = ApplicationProvider.getApplicationContext<Application>()
            val viewModel = MainViewModel(app)

            viewModel.openAnalyzerHub()
            assertEquals(ScreenDestination.Analyzer, viewModel.currentScreen.value)
            assertEquals(ActiveToolView.None, viewModel.analyzerSubView.value)

            viewModel.setAnalyzerSubView(ActiveToolView.StorageAnalyzer)
            viewModel.setAnalyzerSelectedCategory(FileType.IMAGE)

            // Open image viewer from Analyzer category
            viewModel.openFile(FileUtils.fileToFileItem(photo))
            assertTrue(viewModel.currentScreen.value is ScreenDestination.MediaViewer)

            // Back gesture returns to Analyzer -> StorageAnalyzer -> IMAGE (not outer tools menu)
            assertTrue(viewModel.navigateBack())
            assertEquals(ScreenDestination.Analyzer, viewModel.currentScreen.value)
            assertEquals(ActiveToolView.StorageAnalyzer, viewModel.analyzerSubView.value)
            assertEquals(FileType.IMAGE, viewModel.analyzerSelectedCategory.value)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
