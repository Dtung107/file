package com.example.filemanager.utils

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

object StoragePermissionHelper {

    val LEGACY_STORAGE_PERMISSIONS = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
    )

    fun requiresManageAllFilesAccess(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return sdkInt >= Build.VERSION_CODES.R
    }

    fun buildPackageUriString(packageName: String): String {
        return "package:$packageName"
    }

    fun evaluateStorageAccess(
        sdkInt: Int,
        isExternalStorageManager: Boolean,
        readGranted: Boolean,
        writeGranted: Boolean
    ): Boolean {
        return if (requiresManageAllFilesAccess(sdkInt)) {
            isExternalStorageManager
        } else if (sdkInt <= Build.VERSION_CODES.Q) {
            readGranted && writeGranted
        } else {
            readGranted
        }
    }

    fun resolveManageStorageAction(
        perAppResolvable: Boolean,
        generalResolvable: Boolean
    ): String {
        return when {
            perAppResolvable -> Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
            generalResolvable -> Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
            else -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
    }

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (requiresManageAllFilesAccess()) {
            evaluateStorageAccess(
                sdkInt = Build.VERSION.SDK_INT,
                isExternalStorageManager = runCatching { Environment.isExternalStorageManager() }.getOrDefault(false),
                readGranted = true,
                writeGranted = true
            )
        } else {
            val readGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            evaluateStorageAccess(
                sdkInt = Build.VERSION.SDK_INT,
                isExternalStorageManager = false,
                readGranted = readGranted,
                writeGranted = writeGranted
            )
        }
    }

    fun createManageAppAllFilesIntent(packageName: String): Intent {
        return Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse(buildPackageUriString(packageName))
        }
    }

    fun createManageAllFilesFallbackIntent(): Intent {
        return Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    }

    fun createAppDetailsFallbackIntent(packageName: String): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse(buildPackageUriString(packageName))
        }
    }

    fun requestAllFilesAccess(
        context: Context,
        manageStorageLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>,
        legacyPermissionsLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    ) {
        if (requiresManageAllFilesAccess()) {
            val pm = context.packageManager
            val perAppIntent = createManageAppAllFilesIntent(context.packageName)
            val fallbackIntent = createManageAllFilesFallbackIntent()
            val appDetailsIntent = createAppDetailsFallbackIntent(context.packageName)

            val candidate = when {
                perAppIntent.resolveActivity(pm) != null -> perAppIntent
                fallbackIntent.resolveActivity(pm) != null -> fallbackIntent
                else -> appDetailsIntent
            }

            try {
                manageStorageLauncher.launch(candidate)
            } catch (_: Exception) {
                runCatching { manageStorageLauncher.launch(fallbackIntent) }
                    .onFailure {
                        runCatching { manageStorageLauncher.launch(appDetailsIntent) }
                    }
            }
        } else {
            legacyPermissionsLauncher.launch(LEGACY_STORAGE_PERMISSIONS)
        }
    }
}

@Stable
class StoragePermissionState(
    initialGranted: Boolean,
    private val refreshAction: () -> Boolean,
    private val requestAction: () -> Unit
) {
    var hasPermission by mutableStateOf(initialGranted)
        internal set

    fun refresh(): Boolean {
        val granted = refreshAction()
        hasPermission = granted
        return granted
    }

    fun requestPermission() {
        requestAction()
    }
}

@Composable
fun rememberStoragePermissionState(
    onPermissionChanged: (Boolean) -> Unit = {},
    onPermissionGranted: () -> Unit = {}
): StoragePermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnChanged by rememberUpdatedState(onPermissionChanged)
    val currentOnGranted by rememberUpdatedState(onPermissionGranted)

    lateinit var stateHolder: StoragePermissionState

    val updateState: () -> Boolean = {
        val prev = stateHolder.hasPermission
        val nowGranted = StoragePermissionHelper.hasAllFilesAccess(context)
        stateHolder.hasPermission = nowGranted
        if (prev != nowGranted) {
            currentOnChanged(nowGranted)
        }
        if (!prev && nowGranted) {
            currentOnGranted()
        }
        nowGranted
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        updateState()
    }

    val legacyPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateState()
    }

    stateHolder = remember(context) {
        StoragePermissionState(
            initialGranted = StoragePermissionHelper.hasAllFilesAccess(context),
            refreshAction = { updateState() },
            requestAction = {
                StoragePermissionHelper.requestAllFilesAccess(
                    context = context,
                    manageStorageLauncher = manageStorageLauncher,
                    legacyPermissionsLauncher = legacyPermissionsLauncher
                )
            }
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                updateState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return stateHolder
}
