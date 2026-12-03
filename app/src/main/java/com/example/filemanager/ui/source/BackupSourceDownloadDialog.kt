package com.example.filemanager.ui.source

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.filemanager.extensions.GitHubApkPushManager
import com.example.filemanager.extensions.GitHubIntegrationService
import com.example.filemanager.extensions.ServiceCallResult
import com.example.filemanager.extensions.WorkflowRunSummary
import com.example.filemanager.model.FileItem
import com.example.filemanager.ui.extensions.openExternalUrl
import com.example.ui.theme.FileManagerThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Backup Source Download & GitHub Sync Window ("Cửa sổ dự phòng: Tải về mã nguồn cập nhật").
 * Designed to bridge AI Studio Preview (cloud emulator) and real physical devices:
 * - Exports bundled APK source archive to Download/ or custom SAF/Google Drive destination
 * - Recovers/loads local backup .ZIP archives when an older phone APK lacks the bundled asset
 * - Pushes 1-tap updated source .ZIP to GitHub & triggers .APK build
 * - Downloads latest repository .ZIP directly from GitHub onto phone Download/ and checks latest .APK run
 */
@Composable
fun BackupSourceDownloadDialog(
    pushManager: GitHubApkPushManager,
    onDismiss: () -> Unit,
    onPackageUpdated: ((PackagedSourceSummary, File?) -> Unit)? = null,
    onOpenArchiveViewer: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gitHubState by pushManager.state.collectAsState()
    val colorScheme = MaterialTheme.colorScheme
    val techColors = FileManagerThemeTokens.colors

    var summary by remember { mutableStateOf(PackagedSourceSummary()) }
    var activeZipFile by remember { mutableStateOf<File?>(null) }
    var isScanning by remember { mutableStateOf(true) }
    var isWorking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    var ownerInput by remember(gitHubState.verifiedUser?.login) {
        mutableStateOf(gitHubState.verifiedUser?.login.orEmpty())
    }
    var repoInput by remember(gitHubState.effectiveRepoName) {
        mutableStateOf(gitHubState.effectiveRepoName)
    }
    var tokenInput by remember(gitHubState.verifiedToken) {
        mutableStateOf(gitHubState.verifiedToken)
    }
    var showToken by remember { mutableStateOf(false) }
    var latestRun by remember { mutableStateOf<WorkflowRunSummary?>(null) }

    val githubService = remember { GitHubIntegrationService() }

    fun refreshChannels(preferredFile: File? = activeZipFile, origin: SourcePackageOrigin = SourcePackageOrigin.CUSTOM_IMPORTED) {
        isScanning = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                SourcePackageHelper.inspectAvailableSourcePackage(context, preferredFile, origin)
            }
            summary = loaded
            if (loaded.deviceBackupFile != null) {
                activeZipFile = loaded.deviceBackupFile
            } else if (loaded.sourceFile != null) {
                activeZipFile = loaded.sourceFile
            }
            isScanning = false
            onPackageUpdated?.invoke(loaded, activeZipFile)
        }
    }

    LaunchedEffect(Unit) {
        refreshChannels(null, SourcePackageOrigin.BUNDLED_ASSET)
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { targetUri: Uri? ->
        if (targetUri != null) {
            isWorking = true
            statusMessage = null
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    SourcePackageHelper.writeZipToUri(context, targetUri, activeZipFile)
                }
                isWorking = false
                if (res != null) {
                    activeZipFile = res.first
                    statusIsError = false
                    statusMessage = "Đã lưu bản sao dự phòng: ${res.second}"
                    refreshChannels(res.first, SourcePackageOrigin.CUSTOM_IMPORTED)
                } else {
                    statusIsError = true
                    statusMessage = "Không thể ghi tệp .ZIP vào vị trí đã chọn."
                }
            }
        }
    }

    val openZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { sourceUri: Uri? ->
        if (sourceUri != null) {
            isWorking = true
            statusMessage = null
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    SourcePackageHelper.importZipFromUri(context, sourceUri)
                }
                isWorking = false
                if (imported != null) {
                    activeZipFile = imported
                    statusIsError = false
                    statusMessage = "Đã nạp tệp mã nguồn dự phòng từ máy (${FileItem.formatBytes(imported.length())})."
                    refreshChannels(imported, SourcePackageOrigin.CUSTOM_IMPORTED)
                } else {
                    statusIsError = true
                    statusMessage = "Tệp đã chọn không phải gói mã nguồn .ZIP hợp lệ."
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surface,
                border = BorderStroke(1.dp, techColors.cyanGlow.copy(alpha = 0.45f)),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .heightIn(max = 680.dp)
                    .testTag("backup_source_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainerLowest)
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = techColors.cyanGlow.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, techColors.cyanGlow.copy(alpha = 0.45f)),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Backup,
                                        contentDescription = null,
                                        tint = techColors.cyanGlow,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Cửa sổ dự phòng mã nguồn",
                                    color = colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Tải về .ZIP & đồng bộ bản cập nhật sang điện thoại",
                                    color = techColors.mutedText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { refreshChannels(activeZipFile) },
                                enabled = !isScanning && !isWorking,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("backup_refresh_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Quét lại nguồn",
                                    tint = techColors.cyanGlow,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("backup_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Đóng",
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colorScheme.outline)

                    // Scrollable Body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 1. Live Multi-Source Status Matrix
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "TRẠNG THÁI NGUỒN CẬP NHẬT",
                                    color = techColors.cyanGlow,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                StatusChannelRow(
                                    label = "Gói tích hợp APK",
                                    ready = summary.hasBundledAsset,
                                    detail = if (isScanning) {
                                        "Đang kiểm tra..."
                                    } else if (summary.hasBundledAsset) {
                                        "${summary.totalFiles} tệp • ${FileItem.formatBytes(summary.zipBytes)}"
                                    } else {
                                        "Chưa có trong APK này"
                                    }
                                )
                                val backupFile = summary.deviceBackupFile ?: activeZipFile
                                StatusChannelRow(
                                    label = "Bản lưu trên máy",
                                    ready = backupFile != null && backupFile.exists(),
                                    detail = if (backupFile != null && backupFile.exists()) {
                                        "${backupFile.name} (${FileItem.formatBytes(backupFile.length())})"
                                    } else {
                                        "Chưa có trong Download/"
                                    }
                                )
                                val repoLabel = if (ownerInput.isNotBlank() && repoInput.isNotBlank()) {
                                    "${ownerInput.trim()}/${repoInput.trim()}"
                                } else {
                                    "Chưa nhập Repo GitHub"
                                }
                                StatusChannelRow(
                                    label = "Kênh GitHub",
                                    ready = ownerInput.isNotBlank() && repoInput.isNotBlank(),
                                    detail = repoLabel
                                )
                            }
                        }

                        // Status Notification Banner
                        statusMessage?.let { msg ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (statusIsError) colorScheme.error.copy(alpha = 0.14f) else techColors.success.copy(alpha = 0.14f),
                                border = BorderStroke(
                                    1.dp,
                                    if (statusIsError) colorScheme.error.copy(alpha = 0.45f) else techColors.success.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (statusIsError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = if (statusIsError) colorScheme.error else techColors.success,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = msg,
                                        color = colorScheme.onSurface,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        // 2. Local / Preview Export & Recovery Actions
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "1. TẢI VỀ / XUẤT TỆP .ZIP TRỰC TIẾP",
                                    color = colorScheme.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                Button(
                                    onClick = {
                                        if (!isWorking && summary.isReady) {
                                            isWorking = true
                                            statusMessage = null
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    SourcePackageHelper.exportSourceZipToDevice(context, activeZipFile)
                                                }
                                                isWorking = false
                                                if (res != null) {
                                                    activeZipFile = res.first
                                                    statusIsError = false
                                                    statusMessage = "Đã xuất vào: ${res.second}"
                                                    refreshChannels(res.first, SourcePackageOrigin.DEVICE_DOWNLOADS)
                                                } else {
                                                    statusIsError = true
                                                    statusMessage = "Không thể xuất gói mã nguồn .ZIP."
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isWorking && summary.isReady,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.Transparent,
                                        contentColor = Color.Black
                                    ),
                                    contentPadding = PaddingValues(0.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            brush = Brush.horizontalGradient(
                                                listOf(techColors.cyanGlow, techColors.goldAccent)
                                            )
                                        )
                                        .testTag("backup_export_downloads_button")
                                ) {
                                    if (isWorking) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            color = Color.Black,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Đang xử lý...", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    } else {
                                        Icon(Icons.Default.CloudDownload, null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            "Tải về Download/ ($EXPORT_FILE_NAME)",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isWorking && summary.isReady) {
                                                createDocumentLauncher.launch(EXPORT_FILE_NAME)
                                            }
                                        },
                                        enabled = !isWorking && summary.isReady,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, techColors.cyanGlow.copy(alpha = 0.55f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                    ) {
                                        Icon(Icons.Default.DriveFileMove, null, tint = techColors.cyanGlow, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Lưu Drive / SAF", color = techColors.cyanGlow, fontSize = 11.5.sp, maxLines = 1)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            if (!isWorking) {
                                                openZipLauncher.launch(
                                                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                                                )
                                            }
                                        },
                                        enabled = !isWorking,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, techColors.goldAccent.copy(alpha = 0.55f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                            .testTag("backup_pick_local_zip_button")
                                    ) {
                                        Icon(Icons.Default.FolderOpen, null, tint = techColors.goldAccent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Nạp .ZIP từ máy", color = techColors.goldAccent, fontSize = 11.5.sp, maxLines = 1)
                                    }
                                }

                                val readyFile = activeZipFile?.takeIf { it.exists() }
                                if (readyFile != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (onOpenArchiveViewer != null) {
                                            TextButton(
                                                onClick = {
                                                    onDismiss()
                                                    onOpenArchiveViewer(readyFile)
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Default.FolderZip, null, tint = techColors.cyanGlow, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Mở xem .ZIP", color = techColors.cyanGlow, fontSize = 11.5.sp)
                                            }
                                        }
                                        TextButton(
                                            onClick = { SourcePackageHelper.shareExportedZip(context, readyFile) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Share, null, tint = techColors.goldAccent, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Chia sẻ .ZIP", color = techColors.goldAccent, fontSize = 11.5.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // 3. GitHub Bridge (Push from Preview OR Pull to Phone)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, techColors.violetGlow.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "2. CẦU NỐI DỰ PHÒNG PREVIEW ↔ ĐIỆN THOẠI (GITHUB)",
                                    color = techColors.violetGlow,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Trên AI Studio Preview: bấm \"Đẩy lên GitHub & Tạo .APK\" để đồng bộ bản mới này. Trên điện thoại: bấm \"Tải mã nguồn từ GitHub\" hoặc mở link Actions tải tệp .APK.",
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = ownerInput,
                                        onValueChange = { ownerInput = it },
                                        label = { Text("Tài khoản GitHub", fontSize = 11.sp) },
                                        placeholder = { Text("username", fontSize = 11.5.sp) },
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = techColors.cyanGlow,
                                            unfocusedBorderColor = colorScheme.outline,
                                            focusedTextColor = colorScheme.onSurface,
                                            unfocusedTextColor = colorScheme.onSurface
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = repoInput,
                                        onValueChange = { repoInput = it },
                                        label = { Text("Tên Repo", fontSize = 11.sp) },
                                        placeholder = { Text("filemanagerpro-android", fontSize = 11.5.sp) },
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = techColors.violetGlow,
                                            unfocusedBorderColor = colorScheme.outline,
                                            focusedTextColor = colorScheme.onSurface,
                                            unfocusedTextColor = colorScheme.onSurface
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                OutlinedTextField(
                                    value = tokenInput,
                                    onValueChange = { tokenInput = GitHubApkPushManager.sanitizeToken(it) },
                                    label = { Text("GitHub Token (bắt buộc để Đẩy / Repo riêng tư)", fontSize = 11.sp) },
                                    placeholder = { Text("ghp_...", fontSize = 11.5.sp) },
                                    singleLine = true,
                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showToken = !showToken }) {
                                            Icon(
                                                imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (showToken) "Ẩn Token" else "Hiện Token",
                                                tint = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = techColors.violetGlow,
                                        unfocusedBorderColor = colorScheme.outline,
                                        focusedTextColor = colorScheme.onSurface,
                                        unfocusedTextColor = colorScheme.onSurface
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Push 1-tap from Preview/Device to GitHub + Trigger APK build
                                Button(
                                    onClick = {
                                        if (!gitHubState.isPushing && !isWorking && summary.isReady) {
                                            statusMessage = null
                                            scope.launch {
                                                val workingZip = withContext(Dispatchers.IO) {
                                                    SourcePackageHelper.prepareWorkingZipCopy(context, activeZipFile)
                                                }
                                                if (workingZip == null) {
                                                    statusIsError = true
                                                    statusMessage = "Không chuẩn bị được tệp .ZIP để đẩy lên GitHub."
                                                    return@launch
                                                }
                                                activeZipFile = workingZip
                                                pushManager.pushSourceAndBuildApk(
                                                    rawToken = tokenInput,
                                                    sourceDir = workingZip,
                                                    rawRepoName = repoInput.ifBlank { gitHubState.effectiveRepoName },
                                                    isPrivate = false
                                                )
                                            }
                                        }
                                    },
                                    enabled = !gitHubState.isPushing && !isWorking && summary.isReady && tokenInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = techColors.violetGlow,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 44.dp)
                                        .testTag("backup_push_github_button")
                                ) {
                                    Icon(Icons.Default.CloudUpload, null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Đẩy bản cập nhật lên GitHub & Tạo .APK",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }

                                // Pull latest ZIP from GitHub -> Download/
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isWorking && ownerInput.isNotBlank() && repoInput.isNotBlank()) {
                                                isWorking = true
                                                statusMessage = null
                                                scope.launch {
                                                    val dest = SourcePackageHelper.internalExportFile(context)
                                                    val res = githubService.downloadRepositoryArchive(
                                                        owner = ownerInput,
                                                        repoName = repoInput,
                                                        destinationFile = dest,
                                                        rawToken = tokenInput
                                                    )
                                                    isWorking = false
                                                    when (res) {
                                                        is ServiceCallResult.Success -> {
                                                            val mirrored = withContext(Dispatchers.IO) {
                                                                SourcePackageHelper.mirrorZipToDownloads(context, res.data)
                                                            }
                                                            activeZipFile = mirrored.first
                                                            statusIsError = false
                                                            statusMessage = "Đã tải mã nguồn từ GitHub vào: ${mirrored.second}"
                                                            refreshChannels(mirrored.first, SourcePackageOrigin.GITHUB_DOWNLOAD)
                                                        }
                                                        is ServiceCallResult.AuthExpired -> {
                                                            statusIsError = true
                                                            statusMessage = res.message
                                                        }
                                                        is ServiceCallResult.HttpFailure -> {
                                                            statusIsError = true
                                                            statusMessage = res.message
                                                        }
                                                        is ServiceCallResult.NetworkFailure -> {
                                                            statusIsError = true
                                                            statusMessage = res.message
                                                        }
                                                    }
                                                }
                                            } else {
                                                statusIsError = true
                                                statusMessage = "Hãy nhập Tài khoản GitHub và Tên Repo để tải về."
                                            }
                                        },
                                        enabled = !isWorking && !gitHubState.isPushing,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, techColors.cyanGlow.copy(alpha = 0.6f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                            .testTag("backup_pull_github_button")
                                    ) {
                                        Icon(Icons.Default.CloudDownload, null, tint = techColors.cyanGlow, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Tải .ZIP từ GitHub", color = techColors.cyanGlow, fontSize = 11.5.sp, maxLines = 1)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            if (ownerInput.isNotBlank() && repoInput.isNotBlank()) {
                                                scope.launch {
                                                    when (val runRes = githubService.fetchLatestWorkflowRun(tokenInput, ownerInput, repoInput)) {
                                                        is ServiceCallResult.Success -> {
                                                            latestRun = runRes.data
                                                            val targetUrl = runRes.data?.htmlUrl?.takeIf { it.isNotBlank() }
                                                                ?: "https://github.com/${ownerInput.trim()}/${GitHubApkPushManager.sanitizeRepoName(repoInput)}/actions"
                                                            openExternalUrl(context, targetUrl)
                                                        }
                                                        else -> {
                                                            val fallbackUrl = "https://github.com/${ownerInput.trim()}/${GitHubApkPushManager.sanitizeRepoName(repoInput)}/actions"
                                                            openExternalUrl(context, fallbackUrl)
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        enabled = ownerInput.isNotBlank() && repoInput.isNotBlank(),
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, techColors.success.copy(alpha = 0.6f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                            .testTag("backup_open_actions_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Launch, null, tint = techColors.success, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Tải .APK Actions", color = techColors.success, fontSize = 11.5.sp, maxLines = 1)
                                    }
                                }

                                if (gitHubState.isPushing) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        LinearProgressIndicator(
                                            progress = { gitHubState.pushProgress },
                                            color = techColors.violetGlow,
                                            trackColor = colorScheme.outline,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                        )
                                        Text(
                                            text = gitHubState.pushStatusText,
                                            color = techColors.cyanGlow,
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                gitHubState.lastPushError?.let { err ->
                                    Text(text = err, color = colorScheme.error, fontSize = 11.sp)
                                }

                                gitHubState.lastPushSuccess?.let { success ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = techColors.success.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, techColors.success.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { openExternalUrl(context, success.actionsUrl) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Default.RocketLaunch, null, tint = techColors.success, modifier = Modifier.size(16.dp))
                                            Text(
                                                text = "Đã đẩy ${success.uploadedFilesCount} tệp lên ${success.repoFullName}. Bấm để mở trang tải .APK!",
                                                color = colorScheme.onSurface,
                                                fontSize = 11.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }

                                latestRun?.let { run ->
                                    Text(
                                        text = "Bản dựng gần nhất: ${run.name} • ${run.status}${run.conclusion?.let { " ($it)" } ?: ""}",
                                        color = techColors.cyanGlow,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChannelRow(
    label: String,
    ready: Boolean,
    detail: String
) {
    val colorScheme = MaterialTheme.colorScheme
    val techColors = FileManagerThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (ready) techColors.success else techColors.warning)
            )
            Text(
                text = label,
                color = colorScheme.onSurfaceVariant,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = detail,
            color = if (ready) colorScheme.onSurface else techColors.warning,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
}
