package com.example

import android.Manifest
import android.os.Build
import android.provider.Settings
import com.example.filemanager.utils.StoragePermissionHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePermissionHelperTest {

    @Test
    fun requiresManageAllFilesAccess_trueOnAndroid11AndAbove() {
        assertFalse(StoragePermissionHelper.requiresManageAllFilesAccess(Build.VERSION_CODES.P))
        assertFalse(StoragePermissionHelper.requiresManageAllFilesAccess(Build.VERSION_CODES.Q))
        assertTrue(StoragePermissionHelper.requiresManageAllFilesAccess(Build.VERSION_CODES.R))
        assertTrue(StoragePermissionHelper.requiresManageAllFilesAccess(Build.VERSION_CODES.TIRAMISU))
        assertTrue(StoragePermissionHelper.requiresManageAllFilesAccess(36))
    }

    @Test
    fun evaluateStorageAccess_handlesScopedAndLegacyApiLevels() {
        // Android 11+ (R and newer) relies solely on isExternalStorageManager
        assertTrue(
            StoragePermissionHelper.evaluateStorageAccess(
                sdkInt = Build.VERSION_CODES.R,
                isExternalStorageManager = true,
                readGranted = false,
                writeGranted = false
            )
        )
        assertFalse(
            StoragePermissionHelper.evaluateStorageAccess(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isExternalStorageManager = false,
                readGranted = true,
                writeGranted = true
            )
        )

        // Android 10 (Q) and below require both READ_EXTERNAL_STORAGE & WRITE_EXTERNAL_STORAGE
        assertTrue(
            StoragePermissionHelper.evaluateStorageAccess(
                sdkInt = Build.VERSION_CODES.Q,
                isExternalStorageManager = false,
                readGranted = true,
                writeGranted = true
            )
        )
        assertFalse(
            StoragePermissionHelper.evaluateStorageAccess(
                sdkInt = Build.VERSION_CODES.Q,
                isExternalStorageManager = true,
                readGranted = true,
                writeGranted = false
            )
        )
    }

    @Test
    fun resolveManageStorageAction_fallsBackSafely() {
        assertEquals(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            StoragePermissionHelper.resolveManageStorageAction(
                perAppResolvable = true,
                generalResolvable = true
            )
        )
        assertEquals(
            Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
            StoragePermissionHelper.resolveManageStorageAction(
                perAppResolvable = false,
                generalResolvable = true
            )
        )
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            StoragePermissionHelper.resolveManageStorageAction(
                perAppResolvable = false,
                generalResolvable = false
            )
        )
    }

    @Test
    fun buildPackageUriString_andLegacyPermissionsArray() {
        assertEquals(
            "package:com.aistudio.filemanagerpro.flmpro",
            StoragePermissionHelper.buildPackageUriString("com.aistudio.filemanagerpro.flmpro")
        )
        assertArrayEquals(
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ),
            StoragePermissionHelper.LEGACY_STORAGE_PERMISSIONS
        )
    }
}
