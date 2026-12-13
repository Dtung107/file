package com.example.filemanager.utils

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

/**
 * Google Play compliant Storage Access Framework (SAF) helper.
 * Replaces legacy broad storage permissions (MANAGE_EXTERNAL_STORAGE, READ/WRITE_EXTERNAL_STORAGE)
 * with standard Android Storage Access Framework directory & file pickers.
 */
object StoragePermissionHelper {

    fun hasSafAccess(context: Context): Boolean {
        return SafManager.hasAnySafFolderGranted(context)
    }

    fun getGrantedSafFolderCount(context: Context): Int {
        return SafManager.getPersistedSafFolders(context).size
    }

    fun isLocalDirectoryReadable(directory: File): Boolean {
        return runCatching {
            directory.exists() && directory.isDirectory && directory.canRead() && directory.listFiles() != null
        }.getOrDefault(false)
    }

    fun evaluateSafAccessState(persistedUriCount: Int): Boolean {
        return persistedUriCount > 0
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
    onPermissionGranted: () -> Unit = {},
    onSafUriGranted: (Uri) -> Unit = {}
): StoragePermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnChanged by rememberUpdatedState(onPermissionChanged)
    val currentOnGranted by rememberUpdatedState(onPermissionGranted)
    val currentOnSafUriGranted by rememberUpdatedState(onSafUriGranted)

    lateinit var stateHolder: StoragePermissionState

    val updateState: () -> Boolean = {
        val prev = stateHolder.hasPermission
        val nowGranted = StoragePermissionHelper.hasSafAccess(context)
        stateHolder.hasPermission = nowGranted
        if (prev != nowGranted) {
            currentOnChanged(nowGranted)
        }
        if (nowGranted) {
            currentOnGranted()
        }
        nowGranted
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            SafManager.takePersistableUriPermission(context, uri)
            currentOnSafUriGranted(uri)
            updateState()
        }
    }

    stateHolder = remember(context) {
        StoragePermissionState(
            initialGranted = StoragePermissionHelper.hasSafAccess(context),
            refreshAction = { updateState() },
            requestAction = {
                safTreeLauncher.launch(null)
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
