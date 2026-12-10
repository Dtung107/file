package com.example.filemanager.ui.source

import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.filemanager.model.FileItem
import com.example.filemanager.ui.components.DarkPremiumBackdrop
import com.example.filemanager.ui.components.PremiumFeatureCard
import com.example.filemanager.ui.components.PremiumSectionHeader
import com.example.filemanager.ui.extensions.GitHubEnvSettingsDialog
import com.example.filemanager.viewmodel.MainViewModel
import com.example.ui.theme.CharcoalBackground
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CharcoalSurfaceHighlight
import com.example.ui.theme.ColorSuccessGreen
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.ObsidianCardTop
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletGlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePackageScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenArchiveViewer: (File) -> Unit,
    onOpenFolderInExplorer: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var summary by remember { mutableStateOf(PackagedSourceSummary()) }
    var isScanning by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }
    var exportedZipFile by remember { mutableStateOf<File?>(null) }
    var savedDisplayPath by remember { mutableStateOf<String?>(null) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { targetUri: Uri? ->
        if (targetUri != null) {
            isExporting = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    SourcePackageHelper.writeZipToUri(context, targetUri, exportedZipFile ?: summary.sourceFile)
                }
                isExporting = false
                if (result != null) {
                    exportedZipFile = result.first
                    savedDisplayPath = result.second
                    snackbarHostState.showSnackbar("Đã lưu vào vị trí đã chọn")
                } else {
                    snackbarHostState.showSnackbar("Không thể ghi tệp .zip vào vị trí đã chọn")
                }
            }
        }
    }

    val openFallbackZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { sourceUri: Uri? ->
        if (sourceUri != null) {
            isScanning = true
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    SourcePackageHelper.importZipFromUri(context, sourceUri)
                }
                if (imported != null) {
                    exportedZipFile = imported
                    savedDisplayPath = imported.absolutePath
                    summary = withContext(Dispatchers.IO) {
                        SourcePackageHelper.inspectAvailableSourcePackage(
                            context,
                            preferredFile = imported,
                            preferredOrigin = SourcePackageOrigin.CUSTOM_IMPORTED
                        )
                    }
                    snackbarHostState.showSnackbar("Đã nạp gói mã nguồn .ZIP dự phòng thành công")
                } else {
                    snackbarHostState.showSnackbar("Tệp đã chọn không hợp lệ")
                }
                isScanning = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            SourcePackageHelper.inspectAvailableSourcePackage(context)
        }
        summary = loaded
        if (loaded.sourceFile != null) {
            exportedZipFile = loaded.sourceFile
            savedDisplayPath = loaded.sourceFile.absolutePath
        }
        isScanning = false
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Sao lưu & Đồng bộ mã nguồn",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Text(
                            text = "Bản sao mã nguồn đầy đủ của phiên bản APK hiện tại",
                            color = TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianDeep.copy(alpha = 0.92f)
                )
            )
        },
        containerColor = CharcoalBackground
    ) { padding ->
        DarkPremiumBackdrop(
            modifier = Modifier.padding(padding)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
            ) {
                val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp

                val heroCard: @Composable () -> Unit = {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.42f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        CyanGlow.copy(alpha = 0.14f),
                                        ObsidianCardTop,
                                        VioletGlow.copy(alpha = 0.14f)
                                    )
                                )
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = GoldAccent.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f)),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Inventory2,
                                                contentDescription = null,
                                                tint = GoldAccent,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = EXPORT_FILE_NAME,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isScanning) {
                                                "Đang kiểm tra gói mã nguồn..."
                                            } else if (summary.isReady) {
                                                "${summary.totalFiles} tệp • Nén ${FileItem.formatBytes(summary.zipBytes)} • ${summary.origin.label}"
                                            } else {
                                                "Chưa tìm thấy tệp đóng gói — dùng Cửa sổ dự phòng bên dưới"
                                            },
                                            color = if (summary.isReady || isScanning) CyanAccent else GoldAccent,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = (if (summary.isReady) ColorSuccessGreen else GoldAccent).copy(alpha = 0.16f),
                                    border = BorderStroke(
                                        1.dp,
                                        (if (summary.isReady) ColorSuccessGreen else GoldAccent).copy(alpha = 0.45f)
                                    )
                                ) {
                                    Text(
                                        text = if (summary.isReady) "100% READY" else "DỰ PHÒNG",
                                        color = if (summary.isReady) ColorSuccessGreen else GoldAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = "Bao gồm toàn bộ mã nguồn Kotlin/Compose giao diện Dark Premium, trình chỉnh sửa Hex Editor, quản lý file nén, xoay màn hình tự động, biểu tượng launcher và workflow GitHub Actions build .APK.",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )

                            // Primary Download Button
                            Button(
                                onClick = {
                                    if (!isExporting && summary.isReady) {
                                        isExporting = true
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                SourcePackageHelper.exportSourceZipToDevice(
                                                    context,
                                                    exportedZipFile ?: summary.sourceFile
                                                )
                                            }
                                            isExporting = false
                                            if (result != null) {
                                                exportedZipFile = result.first
                                                savedDisplayPath = result.second
                                                snackbarHostState.showSnackbar("Đã lưu vào: ${result.second}")
                                            } else {
                                                snackbarHostState.showSnackbar("Không thể xuất tệp .zip mã nguồn")
                                            }
                                        }
                                    } else if (!summary.isReady) {
                                        showBackupDialog = true
                                    }
                                },
                                enabled = !isExporting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(0.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        brush = Brush.horizontalGradient(
                                            listOf(CyanGlow, Color(0xFF38BDF8), GoldAccent)
                                        )
                                    )
                                    .testTag("download_updated_source_zip_button")
                            ) {
                                if (isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.Black,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Đang lưu tệp .ZIP...", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                } else {
                                    Icon(
                                        imageVector = if (summary.isReady) Icons.Default.Download else Icons.Default.Backup,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (summary.isReady) {
                                            "Tải về mã nguồn cập nhật (.ZIP)"
                                        } else {
                                            "Mở Cửa sổ dự phòng (Tải từ GitHub / Máy)"
                                        },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                }
                            }

                            // Choose Custom Save Location (SAF CreateDocument) or Pick Fallback ZIP
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (!isExporting && summary.isReady) {
                                            createDocumentLauncher.launch(EXPORT_FILE_NAME)
                                        } else if (!summary.isReady) {
                                            openFallbackZipLauncher.launch(
                                                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                                            )
                                        }
                                    },
                                    enabled = !isExporting,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("save_as_updated_source_zip_button")
                                ) {
                                    Icon(Icons.Default.DriveFileMove, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (summary.isReady) "Lưu vị trí khác / Drive" else "Chọn .ZIP trên máy",
                                        color = CyanAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                OutlinedButton(
                                    onClick = { showBackupDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("open_backup_window_button")
                                ) {
                                    Icon(Icons.Default.Backup, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "Dự phòng",
                                        color = GoldAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                val previewNoticeCard: @Composable () -> Unit = {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = GoldAccent.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = GoldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Lưu ý đồng bộ: Mọi bản cập nhật mới nhất được hợp nhất tại trang chủ AI Studio. Tệp .ZIP tại đây là bản sao lưu đầy đủ của chính APK bạn đang cài (gồm cấu hình Firebase & khóa ký chuẩn), dùng để lưu dự phòng hoặc đẩy sang GitHub Actions build lại APK.",
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                val confirmationCard: @Composable () -> Unit = {
                    val savedFile = exportedZipFile
                    if (savedFile != null && !savedDisplayPath.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ColorSuccessGreen.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, ColorSuccessGreen.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = ColorSuccessGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Gói mã nguồn sẵn sàng sử dụng",
                                        color = ColorSuccessGreen,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                Text(
                                    text = savedDisplayPath ?: savedFile.absolutePath,
                                    color = TextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onOpenArchiveViewer(savedFile) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.FolderZip, null, tint = CyanGlow, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Xem tệp ZIP", color = CyanGlow, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { SourcePackageHelper.shareExportedZip(context, savedFile) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Share, null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Chia sẻ .ZIP", color = GoldAccent, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                val quickActionsSection: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PremiumSectionHeader(
                            title = "THAO TÁC NHANH VỚI GÓI MÃ NGUỒN",
                            accentColor = VioletGlow
                        )

                        PremiumFeatureCard(
                            title = "Cửa sổ dự phòng: Tải & Đồng bộ mã nguồn",
                            subtitle = "Tải từ GitHub về máy, xuất ra Drive hoặc đẩy cập nhật từ AI Studio Preview",
                            icon = Icons.Default.Backup,
                            accentColor = CyanGlow,
                            badgeText = "DỰ PHÒNG",
                            modifier = Modifier.testTag("source_screen_backup_window_card")
                        ) {
                            showBackupDialog = true
                        }

                        PremiumFeatureCard(
                            title = "Đẩy gói này lên GitHub & Tạo APK",
                            subtitle = "Tự động chọn tệp .ZIP cập nhật & mở cài đặt đẩy 1-Chạm",
                            icon = Icons.Default.RocketLaunch,
                            accentColor = VioletGlow,
                            badgeText = "CI/CD"
                        ) {
                            scope.launch {
                                val prepared = exportedZipFile ?: withContext(Dispatchers.IO) {
                                    SourcePackageHelper.prepareWorkingZipCopy(context, summary.sourceFile)
                                }
                                if (prepared != null) {
                                    exportedZipFile = prepared
                                    val repo = viewModel.gitHubPushManager.state.value.effectiveRepoName
                                    viewModel.gitHubPushManager.updateRepoAndFolderPreferences(repo, prepared.absolutePath)
                                    showGitHubDialog = true
                                } else {
                                    showBackupDialog = true
                                }
                            }
                        }

                        PremiumFeatureCard(
                            title = "Mở trong Trình quản lý tệp",
                            subtitle = "Duyệt thư mục chứa tệp mã nguồn vừa xuất",
                            icon = Icons.Default.FolderOpen,
                            accentColor = GoldAccent
                        ) {
                            scope.launch {
                                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                val targetDir = if (savedDisplayPath?.contains("Download") == true &&
                                    publicDownloads != null && publicDownloads.exists()
                                ) {
                                    publicDownloads
                                } else {
                                    val prepared = exportedZipFile ?: withContext(Dispatchers.IO) {
                                        SourcePackageHelper.prepareWorkingZipCopy(context, summary.sourceFile)
                                    }
                                    prepared?.parentFile ?: publicDownloads
                                }
                                if (targetDir != null) {
                                    onOpenFolderInExplorer(targetDir)
                                } else {
                                    snackbarHostState.showSnackbar("Không tìm thấy thư mục lưu tệp")
                                }
                            }
                        }
                    }
                }

                if (isLandscape) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1.05f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 10.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            heroCard()
                            previewNoticeCard()
                            confirmationCard()
                            quickActionsSection()
                        }
                        LazyColumn(
                            modifier = Modifier
                                .weight(0.95f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                PremiumSectionHeader(
                                    title = "THÀNH PHẦN ĐÓNG GÓI (${summary.totalFiles} TỆP)",
                                    accentColor = CyanAccent
                                )
                            }
                            items(summary.highlightedFiles, key = { it.path }) { entry ->
                                PackagedEntryRow(entry)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item { heroCard() }
                        item { previewNoticeCard() }
                        if (exportedZipFile != null && !savedDisplayPath.isNullOrBlank()) {
                            item { confirmationCard() }
                        }
                        item { quickActionsSection() }

                        if (summary.highlightedFiles.isNotEmpty()) {
                            item {
                                PremiumSectionHeader(
                                    title = "THÀNH PHẦN ĐÓNG GÓI (${summary.totalFiles} TỆP)",
                                    accentColor = CyanAccent
                                )
                            }

                            items(summary.highlightedFiles, key = { it.path }) { entry ->
                                PackagedEntryRow(entry)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGitHubDialog) {
        GitHubEnvSettingsDialog(
            pushManager = viewModel.gitHubPushManager,
            defaultDirectory = exportedZipFile ?: viewModel.currentDirectory.collectAsState().value,
            onDismiss = { showGitHubDialog = false }
        )
    }

    if (showBackupDialog) {
        BackupSourceDownloadDialog(
            pushManager = viewModel.gitHubPushManager,
            onDismiss = { showBackupDialog = false },
            onPackageUpdated = { updatedSummary, updatedFile ->
                summary = updatedSummary
                if (updatedFile != null) {
                    exportedZipFile = updatedFile
                    savedDisplayPath = updatedFile.absolutePath
                }
            },
            onOpenArchiveViewer = onOpenArchiveViewer
        )
    }
}

@Composable
private fun PackagedEntryRow(entry: PackagedEntryInfo) {
    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val badgeColor = when {
                entry.path.endsWith(".kt") -> CyanAccent
                entry.path.endsWith(".yml") || entry.path.contains("keystore") -> VioletGlow
                entry.path.endsWith(".kts") || entry.path.endsWith(".properties") -> GoldAccent
                else -> ColorSuccessGreen
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = entry.path,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = FileItem.formatBytes(entry.sizeBytes),
                color = TextMuted,
                fontSize = 11.sp
            )
        }
    }
}
