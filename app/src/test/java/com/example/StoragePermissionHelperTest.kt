package com.example

import com.example.filemanager.utils.SafManager
import com.example.filemanager.utils.StoragePermissionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class StoragePermissionHelperTest {

    @Test
    fun evaluateSafAccessState_requiresAtLeastOnePersistedUri() {
        assertFalse(StoragePermissionHelper.evaluateSafAccessState(0))
        assertFalse(StoragePermissionHelper.evaluateSafAccessState(-1))
        assertTrue(StoragePermissionHelper.evaluateSafAccessState(1))
        assertTrue(StoragePermissionHelper.evaluateSafAccessState(3))
    }

    @Test
    fun isLocalDirectoryReadable_checksExistenceAndReadability() {
        val tempDir = Files.createTempDirectory("saf_helper_test").toFile()
        try {
            assertTrue(StoragePermissionHelper.isLocalDirectoryReadable(tempDir))
            val nonExistent = tempDir.resolve("does_not_exist")
            assertFalse(StoragePermissionHelper.isLocalDirectoryReadable(nonExistent))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun safManager_isSafUriString_identifiesContentUrisOnly() {
        assertTrue(SafManager.isSafUriString("content://com.android.externalstorage.documents/tree/primary%3ADownload"))
        assertTrue(SafManager.isSafUriString("CONTENT://media/external/file/12"))
        assertFalse(SafManager.isSafUriString("/storage/emulated/0/Download"))
        assertFalse(SafManager.isSafUriString(""))
        assertFalse(SafManager.isSafUriString(null))
        assertEquals(false, SafManager.isSafUriString("file:///tmp/test.txt"))
    }
}
