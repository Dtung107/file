package com.example.filemanager.quickshare

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.filemanager.model.FileItem
import com.example.filemanager.ui.extensions.openExternalUrl
import com.example.filemanager.utils.FileUtils
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
fun QuickShareHomeCard(
    state: QuickShareUiState,
    onOpenQuickShare: () -> Unit,
    onToggleQuickShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    val accent = if (state.isSharingActive) ColorSuccessGreen else CyanGlow

    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    accent.copy(alpha = 0.58f),
                    VioletGlow.copy(alpha = 0.42f)
                )
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.14f),
                        ObsidianCardTop,
                        ObsidianCardBottom
                    )
                )
            )
            .clickable(onClick = onOpenQuickShare)
            .testTag("home_quick_share_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accent.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.WifiTethering,
                            contentDescription = "Chia sẻ nhanh đa nền tảng",
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Chia sẻ nhanh đa nền tảng",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accent.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = if (state.isSharingActive) "ĐANG PHÁT" else "P2P • QR",
                                color = accent,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (state.isSharingActive) {
                            "PIN ${state.pairingPin} • ${state.stagedFiles.size} tệp • ${state.shareUrl}"
                        } else {
                            "Android, iOS, Windows, macOS qua WebRTC, mDNS, QR & Share Sheet"
                        },
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                FilledTonalIconButton(
                    onClick = onToggleQuickShare,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = accent.copy(alpha = 0.18f),
                        contentColor = accent
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_quick_share_toggle_button")
                ) {
                    Icon(
                        imageVector = if (state.isSharingActive) Icons.Default.Stop else Icons.Default.QrCode2,
                        contentDescription = if (state.isSharingActive) "Dừng phát Quick Share" else "Bật Quick Share",
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProtocolBadgePill(label = "mDNS", color = CyanAccent)
                ProtocolBadgePill(label = "WebRTC P2P", color = VioletGlow)
                ProtocolBadgePill(label = "Web Share", color = ElectricBlue)
                ProtocolBadgePill(label = "QR Pairing", color = GoldAccent)
            }
        }
    }
}

@Composable
private fun ProtocolBadgePill(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.11f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.32f))
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun QuickShareDialog(
    initialFiles: List<File> = emptyList(),
    onDismiss: () -> Unit,
    onOpenFile: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    val state by QuickShareEngine.state.collectAsState()
    var isImporting by remember { mutableStateOf(false) }

    LaunchedEffect(initialFiles) {
        if (initialFiles.isNotEmpty()) {
            QuickShareEngine.stageFiles(initialFiles, append = true)
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                isImporting = true
                val files = withContext(Dispatchers.IO) {
                    copyUrisToQuickShareStaging(context, uris)
                }
                QuickShareEngine.stageFiles(files, append = true)
                isImporting = false
            }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                isImporting = true
                val files = withContext(Dispatchers.IO) {
                    copyUrisToQuickShareStaging(context, uris)
                }
                QuickShareEngine.stageFiles(files, append = true)
                isImporting = false
            }
        }
    }

    val qrBitmap = remember(state.shareUrl, state.isSharingActive) {
        if (state.isSharingActive && state.shareUrl.isNotBlank()) {
            runCatching { QrCodeBitmapGenerator.generateBitmap(state.shareUrl, 480) }.getOrNull()
        } else {
            null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianDeep,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.42f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .testTag("quick_share_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    CyanGlow.copy(alpha = 0.14f),
                                    VioletGlow.copy(alpha = 0.12f),
                                    ObsidianCardBottom
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CyanGlow.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.WifiTethering,
                                contentDescription = null,
                                tint = CyanGlow,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Chia sẻ nhanh đa nền tảng",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Android • iOS • Windows • macOS (Không cần cáp)",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("quick_share_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng Quick Share",
                            tint = TextSecondary
                        )
                    }
                }

                HorizontalDivider(color = CharcoalSurfaceHighlight)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    state.statusNotice?.let { notice ->
                        Surface(
                            color = CharcoalSurfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (state.isSharingActive) ColorSuccessGreen else CyanGlow)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = notice,
                                    color = TextPrimary,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }

                    // 1. Staged Files & Pickers
                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "1. Tệp đang chờ gửi (${state.stagedFiles.size})",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                if (state.stagedFiles.isNotEmpty()) {
                                    TextButton(
                                        onClick = { QuickShareEngine.clearStagedFiles() },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Xoá hết", color = ColorErrorRed, fontSize = 11.5.sp)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { documentPicker.launch(arrayOf("*/*")) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("quick_share_pick_files_button")
                                ) {
                                    Icon(Icons.Default.AttachFile, null, tint = CyanGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Chọn tệp", color = TextPrimary, fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        mediaPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, VioletGlow.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("quick_share_pick_media_button")
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, null, tint = VioletGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Ảnh/Video", color = TextPrimary, fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!FileUtils.shareFiles(context, state.stagedFiles)) {
                                            Toast.makeText(context, "Chọn ít nhất 1 tệp để mở Share Sheet", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    enabled = state.stagedFiles.isNotEmpty(),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("quick_share_native_sheet_button")
                                ) {
                                    Icon(Icons.Default.Share, null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Share", color = TextPrimary, fontSize = 11.5.sp, maxLines = 1)
                                }
                            }

                            if (isImporting) {
                                LinearProgressIndicator(
                                    color = CyanGlow,
                                    trackColor = CharcoalSurfaceHighlight,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (state.stagedFiles.isEmpty()) {
                                Text(
                                    text = "Chưa có tệp nào. Hãy chọn tệp từ bộ nhớ máy hoặc ảnh/video để phát qua QR / WebRTC.",
                                    color = TextMuted,
                                    fontSize = 11.5.sp
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    state.stagedFiles.take(10).forEach { file ->
                                        Surface(
                                            color = ObsidianCardBottom,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(0.8.dp, CharcoalSurfaceHighlight),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = CyanAccent,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = file.name,
                                                        color = TextPrimary,
                                                        fontSize = 12.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = FileItem.formatBytes(file.length()),
                                                        color = TextMuted,
                                                        fontSize = 10.5.sp
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { QuickShareEngine.removeStagedFile(file) },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = "Gỡ tệp ${file.name}",
                                                        tint = TextSecondary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (state.stagedFiles.size > 10) {
                                        Text(
                                            text = "...và ${state.stagedFiles.size - 10} tệp khác sẵn sàng truyền tải",
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Broadcast Server + QR Code Pairing + WebRTC Signaling
                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            if (state.isSharingActive) ColorSuccessGreen.copy(alpha = 0.45f) else CharcoalSurfaceHighlight
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "2. Ghép nối QR, WebRTC & Web Share Portal",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )

                            Button(
                                onClick = {
                                    if (state.isSharingActive) {
                                        QuickShareEngine.stopSharing()
                                    } else {
                                        QuickShareEngine.startSharing(context)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isSharingActive) ColorErrorRed else ElectricBlue
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("quick_share_broadcast_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isSharingActive) Icons.Default.Stop else Icons.Default.Podcasts,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (state.isSharingActive) {
                                        "Dừng phát sóng Quick Share"
                                    } else {
                                        "Bắt đầu phát Wi-Fi / WebRTC / QR"
                                    },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }

                            if (state.isSharingActive) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (qrBitmap != null) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color.White,
                                            modifier = Modifier.size(144.dp)
                                        ) {
                                            Image(
                                                bitmap = qrBitmap.asImageBitmap(),
                                                contentDescription = "Mã QR ghép nối Quick Share",
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(6.dp)
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Quét mã QR bằng Camera iPhone/Android hoặc mở địa chỉ sau trên Windows/macOS:",
                                            color = TextSecondary,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        )
                                        Surface(
                                            color = ObsidianCardBottom,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.35f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = state.shareUrl,
                                                color = CyanAccent,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(8.dp)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            ProtocolBadgePill(label = "PIN: ${state.pairingPin}", color = GoldAccent)
                                            if (state.mdnsRegistered) {
                                                ProtocolBadgePill(label = "mDNS OK", color = ColorSuccessGreen)
                                            }
                                            if (state.webrtcPeersConnected > 0) {
                                                ProtocolBadgePill(
                                                    label = "WebRTC: ${state.webrtcPeersConnected}",
                                                    color = VioletGlow
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(state.shareUrl))
                                                    Toast.makeText(context, "Đã sao chép liên kết Quick Share", Toast.LENGTH_SHORT).show()
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Icon(Icons.Default.ContentCopy, null, tint = CyanGlow, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Chép URL", color = TextPrimary, fontSize = 11.sp)
                                            }
                                            OutlinedButton(
                                                onClick = { openExternalUrl(context, state.shareUrl) },
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.Launch, null, tint = ElectricBlue, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Mở Web", color = TextPrimary, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Nearby mDNS / NSD Discovery
                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "3. Khám phá thiết bị lân cận (mDNS)",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                    Text(
                                        text = "Tìm các máy đang mở File Manager Pro cùng mạng Wi-Fi",
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                OutlinedButton(
                                    onClick = { QuickShareEngine.togglePeerDiscovery(context) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (state.isDiscoveringPeers) GoldAccent else CyanGlow.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("quick_share_mdns_scan_button")
                                ) {
                                    Icon(
                                        imageVector = if (state.isDiscoveringPeers) Icons.Default.Radar else Icons.Default.Search,
                                        contentDescription = null,
                                        tint = if (state.isDiscoveringPeers) GoldAccent else CyanGlow,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (state.isDiscoveringPeers) "Dừng quét" else "Quét mDNS",
                                        color = TextPrimary,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }

                            if (state.discoveredPeers.isEmpty()) {
                                Text(
                                    text = if (state.isDiscoveringPeers) {
                                        "Đang dò tín hiệu _filemanagerpro._tcp trên mạng LAN..."
                                    } else {
                                        "Bấm \"Quét mDNS\" để tìm thiết bị lân cận tự động."
                                    },
                                    color = TextMuted,
                                    fontSize = 11.5.sp
                                )
                            } else {
                                state.discoveredPeers.forEach { peer ->
                                    Surface(
                                        color = ObsidianCardBottom,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { openExternalUrl(context, peer.url) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Devices, null, tint = CyanGlow, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(peer.serviceName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                                Text("${peer.hostAddress}:${peer.port}", color = TextSecondary, fontSize = 11.sp)
                                            }
                                            Icon(Icons.AutoMirrored.Filled.Launch, "Mở kết nối", tint = CyanGlow, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Received Files Inbox
                    if (state.receivedFiles.isNotEmpty()) {
                        Surface(
                            color = CharcoalSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ColorSuccessGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "4. Tệp đã nhận (${state.receivedFiles.size})",
                                    color = ColorSuccessGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                state.receivedFiles.forEach { received ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                val file = File(received.path)
                                                if (file.exists()) {
                                                    if (onOpenFile != null) {
                                                        onOpenFile(file)
                                                    } else {
                                                        FileUtils.openWithExternalApp(context, file)
                                                    }
                                                }
                                            }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.DownloadDone, null, tint = ColorSuccessGreen, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(received.name, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(FileItem.formatBytes(received.sizeBytes), color = TextMuted, fontSize = 10.5.sp)
                                        }
                                        Text("Mở", color = CyanGlow, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyUrisToQuickShareStaging(context: Context, uris: List<Uri>): List<File> {
    val stagingDir = File(context.cacheDir, "quickshare_staged").apply { mkdirs() }
    val outFiles = mutableListOf<File>()
    for (uri in uris) {
        runCatching {
            val displayName = resolveUriDisplayName(context, uri)
            val safeName = QuickShareEngine.sanitizeUploadedFileName(displayName)
            var target = File(stagingDir, safeName)
            var idx = 1
            while (target.exists()) {
                val base = target.nameWithoutExtension
                val ext = target.extension
                val candidate = if (ext.isBlank()) "${base}_$idx" else "${base}_$idx.$ext"
                target = File(stagingDir, candidate)
                idx++
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                }
            }
            if (target.exists() && target.length() > 0L) {
                outFiles.add(target)
            }
        }
    }
    return outFiles
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String {
    if ("content".equals(uri.scheme, ignoreCase = true)) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "quickshare_${System.currentTimeMillis()}.bin"
}
