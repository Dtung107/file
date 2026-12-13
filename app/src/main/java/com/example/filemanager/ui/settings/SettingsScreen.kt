package com.example.filemanager.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.filemanager.ui.components.DarkPremiumBackdrop
import com.example.filemanager.ui.components.PremiumSectionHeader
import com.example.filemanager.viewmodel.AppOrientationMode
import com.example.filemanager.viewmodel.MainViewModel
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val showHidden by viewModel.showHiddenFiles.collectAsState()
    val isGridView by viewModel.isGridView.collectAsState()
    val orientationMode by viewModel.orientationMode.collectAsState()
    val startInFilesByDefault by viewModel.startInFilesByDefault.collectAsState()
    val defaultStartupFolderPath by viewModel.defaultStartupFolderPath.collectAsState()

    val persistedSafFolders by viewModel.persistedSafFolders.collectAsState()
    val hasSafAccess = persistedSafFolders.isNotEmpty()

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.handleSafUri(uri, openAfterGrant = false)
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.handlePickedSafFile(uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cài đặt", color = TextPrimary, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianDeep.copy(alpha = 0.94f))
            )
        },
        containerColor = CharcoalBackground
    ) { padding ->
        DarkPremiumBackdrop(
            modifier = Modifier.padding(padding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Display Settings
                item {
                    PremiumSectionHeader(
                        title = "GIAO DIỆN & HIỂN THỊ",
                        accentColor = GoldAccent
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Hiện tệp & thư mục ẩn", color = TextPrimary, fontWeight = FontWeight.Medium)
                                    Text("Hiển thị các tệp bắt đầu bằng dấu chấm (.)", color = TextMuted, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = showHidden,
                                    onCheckedChange = { viewModel.toggleShowHiddenFiles() },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = CyanAccent)
                                )
                            }

                            HorizontalDivider(color = CharcoalDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Chế độ xem dạng lưới (Grid)", color = TextPrimary, fontWeight = FontWeight.Medium)
                                    Text("Hiển thị tệp dưới dạng ô biểu tượng lớn", color = TextMuted, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = isGridView,
                                    onCheckedChange = { viewModel.toggleGridView() },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = GoldAccent)
                                )
                            }

                            HorizontalDivider(color = CharcoalDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Mở thẳng trình xem tệp khi khởi động", color = TextPrimary, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = if (startInFilesByDefault && !defaultStartupFolderPath.isNullOrBlank()) {
                                            "Mặc định: $defaultStartupFolderPath"
                                        } else {
                                            "Tắt • Mở Trang chủ tổng quan khi mở ứng dụng"
                                        },
                                        color = if (startInFilesByDefault) CyanAccent else TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = startInFilesByDefault,
                                    onCheckedChange = { viewModel.setStartInFilesByDefault(it) },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = GoldAccent),
                                    modifier = Modifier.testTag("settings_start_in_files_switch")
                                )
                            }

                            HorizontalDivider(color = CharcoalDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Hướng hiển thị màn hình", color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text("Tự động xoay theo cảm biến hoặc khóa cố định Chân dung / Xoay ngang", color = TextMuted, fontSize = 12.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppOrientationMode.entries.forEach { mode ->
                                        val isSelected = orientationMode == mode
                                        val chipColor = when (mode) {
                                            AppOrientationMode.AUTO -> VioletGlow
                                            AppOrientationMode.PORTRAIT -> CyanAccent
                                            AppOrientationMode.LANDSCAPE -> GoldAccent
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.setOrientationMode(mode) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                width = if (isSelected) 1.4.dp else 1.dp,
                                                color = if (isSelected) chipColor else CharcoalSurfaceHighlight
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (isSelected) chipColor.copy(alpha = 0.18f) else CharcoalBackground,
                                                contentColor = if (isSelected) chipColor else TextSecondary
                                            ),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("settings_orientation_${mode.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = mode.label,
                                                fontSize = 11.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Storage Access Framework (SAF)
                item {
                    PremiumSectionHeader(
                        title = "TRUY CẬP BỘ NHỚ CHUẨN SAF",
                        accentColor = ElectricBlue
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (hasSafAccess) Icons.Default.VerifiedUser else Icons.Default.FolderShared,
                                        contentDescription = null,
                                        tint = if (hasSafAccess) ColorSuccessGreen else CyanAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Storage Access Framework (SAF)",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = (if (hasSafAccess) ColorSuccessGreen else CyanAccent).copy(alpha = 0.16f),
                                    border = BorderStroke(
                                        1.dp,
                                        (if (hasSafAccess) ColorSuccessGreen else CyanAccent).copy(alpha = 0.45f)
                                    )
                                ) {
                                    Text(
                                        text = if (hasSafAccess) "${persistedSafFolders.size} THƯ MỤC" else "CHƯA CHỌN",
                                        color = if (hasSafAccess) ColorSuccessGreen else CyanAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Ứng dụng sử dụng Storage Access Framework (SAF) tiêu chuẩn của Android để bạn chủ động chọn thư mục hoặc tệp cần quản lý, tuân thủ bảo mật Scoped Storage trên Google Play.",
                                color = TextSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { safLauncher.launch(null) },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_manage_storage_button")
                            ) {
                                Icon(Icons.Default.FolderSpecial, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Chọn thư mục cấp quyền (SAF)", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { openDocumentLauncher.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_open_saf_file_button")
                            ) {
                                Icon(Icons.Default.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Mở nhanh một tệp qua SAF", fontWeight = FontWeight.SemiBold)
                            }

                            if (persistedSafFolders.isNotEmpty()) {
                                HorizontalDivider(color = CharcoalDivider, modifier = Modifier.padding(vertical = 12.dp))
                                Text(
                                    text = "Thư mục SAF đã cấp quyền (${persistedSafFolders.size})",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                persistedSafFolders.forEach { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Folder, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.displayName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                            Text(
                                                text = if (entry.isWritable) "Đọc & Ghi" else "Chỉ đọc",
                                                color = TextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                        TextButton(onClick = { viewModel.openSafRoot(entry) }) {
                                            Text("Mở", color = CyanAccent, fontSize = 12.sp)
                                        }
                                        IconButton(
                                            onClick = { viewModel.revokeSafFolder(entry.treeUri) },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Thu hồi quyền", tint = ColorErrorRed, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // About App
                item {
                    PremiumSectionHeader(
                        title = "THÔNG TIN ỨNG DỤNG",
                        accentColor = VioletGlow
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF070E1E),
                                    border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_launcher_dark_premium_1795151421027),
                                        contentDescription = "Biểu tượng ứng dụng",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("FILE MANAGER PRO", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 16.sp)
                                    Text(
                                        text = "Phiên bản ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Bản phát hành chính thức",
                                        color = GoldAccent,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            HorizontalDivider(color = CharcoalDivider, modifier = Modifier.padding(vertical = 4.dp))

                            Text("• Quản lý bộ nhớ: Bộ nhớ trong, Thẻ nhớ SD, SAF / USB OTG, Dual Window", color = TextSecondary, fontSize = 12.sp)
                            Text("• Chia sẻ nhanh đa nền tảng: Truyền tệp Wi-Fi LAN, mã QR và Web Share", color = TextSecondary, fontSize = 12.sp)
                            Text("• Nén & Giải nén: ZIP, 7Z, TAR, GZ, BZ2, XZ, ZSTD hỗ trợ mật khẩu", color = TextSecondary, fontSize = 12.sp)
                            Text("• Phân tích APK: Manifest, CPU ABIs, DEX, Quyền, Chữ ký số", color = TextSecondary, fontSize = 12.sp)
                            Text("• SQLite & Hex Editor: Phân trang lớn, truy vấn SELECT, sửa nhị phân từng byte", color = TextSecondary, fontSize = 12.sp)
                            Text("• Game Data: Nhận diện UnityFS, Unreal PAK, Dalvik DEX, Entropy", color = TextSecondary, fontSize = 12.sp)
                            Text("• An toàn & Riêng tư: Hoạt động hoàn toàn nội bộ, không thu thập dữ liệu hay khóa API", color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
