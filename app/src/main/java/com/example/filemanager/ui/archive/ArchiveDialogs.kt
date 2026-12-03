package com.example.filemanager.ui.archive

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.filemanager.archive.*
import com.example.filemanager.model.FileItem
import com.example.filemanager.utils.FileOperations
import com.example.ui.theme.*
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle

/**
 * Compact, ZArchiver-style "Tạo tệp lưu trữ" dialog designed for crisp mobile ergonomics:
 * - Slim header with item count badge & 3-dot overflow menu
 * - Compact archive name input + "..." folder picker + clickable destination path chip
 * - 2x2 compact selector grid: (Định dạng | Mức độ nén) and (Mã hóa | Chia tệp)
 * - Compact inline password box with visibility eye & "..." generator
 * - Tidy stacked checkboxes + pinned compact footer ("HUỶ" / "OK")
 */
@Composable
fun CreateArchiveDialog(
    initialArchiveName: String,
    initialDestinationDir: File,
    selectedItemCount: Int,
    onDismiss: () -> Unit,
    onConfirmCompress: (ArchiveCompressionConfig) -> Unit,
    onSwitchToExtractOtherFolder: (() -> Unit)? = null
) {
    var selectedFormat by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var archiveName by remember {
        val base = initialArchiveName.ifBlank { "archive" }
        mutableStateOf(ArchiveFormat.replaceExtension(base, ArchiveFormat.ZIP))
    }
    var destinationDir by remember { mutableStateOf(initialDestinationDir) }
    var compressionLevel by remember { mutableStateOf(ArchiveCompressionLevel.FAST) }
    var encryptionMethod by remember { mutableStateOf(ArchiveEncryptionMethod.ZIP_CRYPTO) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var splitOption by remember { mutableStateOf(ArchiveSplitOption.NONE) }
    var deleteSource by remember { mutableStateOf(false) }
    var createSeparate by remember { mutableStateOf(false) }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showFormatMenu by remember { mutableStateOf(false) }
    var showLevelMenu by remember { mutableStateOf(false) }
    var showEncryptionMenu by remember { mutableStateOf(false) }
    var showSplitMenu by remember { mutableStateOf(false) }
    var showPasswordMenu by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }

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
                .padding(horizontal = 18.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CharcoalSurface,
                border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 390.dp)
                    .heightIn(max = 520.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. Compact Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianDeep.copy(alpha = 0.72f))
                            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderZip,
                                contentDescription = null,
                                tint = CyanAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Tạo tệp lưu trữ",
                                color = TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (selectedItemCount > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = ElectricBlue.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "$selectedItemCount mục",
                                        color = CyanAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "Tùy chọn",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                modifier = Modifier.background(CharcoalSurfaceVariant)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Chọn thư mục đích khác...", color = CyanAccent) },
                                    leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = CyanAccent) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showFolderPicker = true
                                    }
                                )
                                if (onSwitchToExtractOtherFolder != null) {
                                    DropdownMenuItem(
                                        text = { Text("Đến thư mục khác để giải nén...", color = ColorWarningAmber) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null, tint = ColorWarningAmber) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onDismiss()
                                            onSwitchToExtractOtherFolder()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Khôi phục cài đặt mặc định", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Refresh, null, tint = TextSecondary) },
                                    onClick = {
                                        showOverflowMenu = false
                                        selectedFormat = ArchiveFormat.ZIP
                                        archiveName = ArchiveFormat.replaceExtension(initialArchiveName.ifBlank { "archive" }, ArchiveFormat.ZIP)
                                        destinationDir = initialDestinationDir
                                        compressionLevel = ArchiveCompressionLevel.FAST
                                        encryptionMethod = ArchiveEncryptionMethod.ZIP_CRYPTO
                                        password = ""
                                        splitOption = ArchiveSplitOption.NONE
                                        deleteSource = false
                                        createSeparate = false
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = CharcoalSurfaceHighlight, thickness = 0.8.dp)

                    // 2. Scrollable compact form body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Archive Name + Destination Picker
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Tệp lưu trữ",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CharcoalBackground,
                                    border = BorderStroke(1.dp, if (!createSeparate) ElectricBlue.copy(alpha = 0.55f) else CharcoalSurfaceHighlight),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (archiveName.isEmpty()) {
                                            Text("archive.zip", color = TextMuted, fontSize = 13.sp)
                                        }
                                        BasicTextField(
                                            value = archiveName,
                                            onValueChange = { archiveName = it },
                                            singleLine = true,
                                            enabled = !createSeparate,
                                            textStyle = TextStyle(
                                                color = if (createSeparate) TextMuted else TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            cursorBrush = SolidColor(CyanAccent),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("create_archive_name_input")
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CharcoalSurfaceVariant,
                                    border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                                    modifier = Modifier
                                        .size(width = 40.dp, height = 38.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showFolderPicker = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("...", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CharcoalBackground.copy(alpha = 0.7f),
                                border = BorderStroke(0.8.dp, CharcoalSurfaceHighlight),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showFolderPicker = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = GoldAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Lưu tại: ${destinationDir.absolutePath}",
                                        color = CyanAccent,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "Đổi thư mục",
                                        tint = TextMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        // Compact 2x2 Grid: Row 1 (Format + Compression Level)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                CompactArchiveSelectorTile(
                                    label = "Định dạng",
                                    value = selectedFormat.displayName,
                                    onClick = { showFormatMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showFormatMenu,
                                    onDismissRequest = { showFormatMenu = false },
                                    modifier = Modifier.background(CharcoalSurfaceVariant)
                                ) {
                                    ArchiveFormat.entries.forEach { fmt ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = fmt.displayName,
                                                    color = if (fmt == selectedFormat) CyanAccent else TextPrimary,
                                                    fontWeight = if (fmt == selectedFormat) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            onClick = {
                                                selectedFormat = fmt
                                                archiveName = ArchiveFormat.replaceExtension(archiveName, fmt)
                                                if (!fmt.supportsEncryption) {
                                                    encryptionMethod = ArchiveEncryptionMethod.NONE
                                                } else if (encryptionMethod == ArchiveEncryptionMethod.NONE) {
                                                    encryptionMethod = ArchiveEncryptionMethod.ZIP_CRYPTO
                                                }
                                                showFormatMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                CompactArchiveSelectorTile(
                                    label = "Mức độ nén",
                                    value = compressionLevel.displayName,
                                    onClick = { showLevelMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showLevelMenu,
                                    onDismissRequest = { showLevelMenu = false },
                                    modifier = Modifier.background(CharcoalSurfaceVariant)
                                ) {
                                    ArchiveCompressionLevel.entries.forEach { lvl ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = lvl.displayName,
                                                    color = if (lvl == compressionLevel) CyanAccent else TextPrimary,
                                                    fontWeight = if (lvl == compressionLevel) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            onClick = {
                                                compressionLevel = lvl
                                                showLevelMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Compact 2x2 Grid: Row 2 (Encryption + Split Volume)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                CompactArchiveSelectorTile(
                                    label = if (selectedFormat.supportsEncryption) "Mã hóa" else "Mã hóa (chỉ ZIP)",
                                    value = if (selectedFormat.supportsEncryption) encryptionMethod.displayName else "Không hỗ trợ",
                                    enabled = selectedFormat.supportsEncryption,
                                    onClick = { showEncryptionMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showEncryptionMenu,
                                    onDismissRequest = { showEncryptionMenu = false },
                                    modifier = Modifier.background(CharcoalSurfaceVariant)
                                ) {
                                    ArchiveEncryptionMethod.entries.forEach { enc ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = enc.displayName,
                                                    color = if (enc == encryptionMethod) CyanAccent else TextPrimary,
                                                    fontWeight = if (enc == encryptionMethod) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            onClick = {
                                                encryptionMethod = enc
                                                showEncryptionMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                CompactArchiveSelectorTile(
                                    label = "Chia tệp",
                                    value = splitOption.displayName,
                                    onClick = { showSplitMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showSplitMenu,
                                    onDismissRequest = { showSplitMenu = false },
                                    modifier = Modifier.background(CharcoalSurfaceVariant)
                                ) {
                                    ArchiveSplitOption.entries.forEach { sp ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = sp.displayName,
                                                    color = if (sp == splitOption) CyanAccent else TextPrimary,
                                                    fontWeight = if (sp == splitOption) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            onClick = {
                                                splitOption = sp
                                                showSplitMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Compact Password Row
                        val passwordEnabled = selectedFormat.supportsEncryption && encryptionMethod != ArchiveEncryptionMethod.NONE
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Mật khẩu", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CharcoalBackground,
                                    border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 10.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            if (password.isEmpty()) {
                                                Text(
                                                    text = if (passwordEnabled) "Nhập mật khẩu (tùy chọn)" else "Không áp dụng",
                                                    color = TextMuted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            BasicTextField(
                                                value = password,
                                                onValueChange = { password = it },
                                                singleLine = true,
                                                enabled = passwordEnabled,
                                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                                textStyle = TextStyle(
                                                    color = if (passwordEnabled) TextPrimary else TextMuted,
                                                    fontSize = 13.sp
                                                ),
                                                cursorBrush = SolidColor(CyanAccent),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        IconButton(
                                            onClick = { passwordVisible = !passwordVisible },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = "Hiện/Ẩn mật khẩu",
                                                tint = CyanAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = CharcoalSurfaceVariant,
                                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                                        modifier = Modifier
                                            .size(width = 40.dp, height = 38.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showPasswordMenu = true }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("...", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = showPasswordMenu,
                                        onDismissRequest = { showPasswordMenu = false },
                                        modifier = Modifier.background(CharcoalSurfaceVariant)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Tạo mật khẩu ngẫu nhiên", color = CyanAccent) },
                                            leadingIcon = { Icon(Icons.Default.Key, null, tint = CyanAccent) },
                                            onClick = {
                                                password = generateRandomPassword(12)
                                                passwordVisible = true
                                                if (selectedFormat.supportsEncryption && encryptionMethod == ArchiveEncryptionMethod.NONE) {
                                                    encryptionMethod = ArchiveEncryptionMethod.AES_256
                                                }
                                                showPasswordMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Xóa mật khẩu", color = TextPrimary) },
                                            leadingIcon = { Icon(Icons.Default.Clear, null, tint = ColorErrorRed) },
                                            onClick = {
                                                password = ""
                                                showPasswordMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Compact Checkboxes
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactArchiveCheckboxRow(
                                checked = deleteSource,
                                label = "Xóa các tệp nguồn sau khi nén",
                                onCheckedChange = { deleteSource = it }
                            )
                            CompactArchiveCheckboxRow(
                                checked = createSeparate,
                                label = if (selectedItemCount > 1) {
                                    "Tạo kho lưu trữ riêng biệt ($selectedItemCount tệp)"
                                } else {
                                    "Tạo kho lưu trữ riêng biệt"
                                },
                                onCheckedChange = { createSeparate = it }
                            )
                        }
                    }

                    HorizontalDivider(color = CharcoalSurfaceHighlight, thickness = 0.8.dp)

                    // 3. Pinned Compact Footer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianDeep.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("create_archive_cancel_button")
                        ) {
                            Text("HUỶ", color = TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                onConfirmCompress(
                                    ArchiveCompressionConfig(
                                        archiveFileName = archiveName.trim().ifEmpty { "archive.${selectedFormat.extension}" },
                                        destinationDir = destinationDir,
                                        format = selectedFormat,
                                        compressionLevel = compressionLevel,
                                        encryptionMethod = encryptionMethod,
                                        password = password,
                                        splitOption = splitOption,
                                        deleteSourceAfterCompression = deleteSource,
                                        createSeparateArchives = createSeparate
                                    )
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricBlue,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("create_archive_confirm_button")
                        ) {
                            Text("OK", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    if (showFolderPicker) {
        FolderPickerDialog(
            title = "Chọn thư mục lưu tệp nén",
            initialDir = destinationDir,
            onDismiss = { showFolderPicker = false },
            onFolderSelected = { chosen ->
                destinationDir = chosen
                showFolderPicker = false
            }
        )
    }
}

@Composable
private fun CompactArchiveSelectorTile(
    label: String,
    value: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = CharcoalBackground,
            border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = value,
                    color = if (enabled) TextPrimary else TextMuted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactArchiveCheckboxRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 3.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = ElectricBlue,
                uncheckedColor = TextSecondary
            ),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Interactive Directory Browser Dialog for picking any destination folder for Compression or Extraction
 */
@Composable
fun FolderPickerDialog(
    title: String,
    initialDir: File,
    showZipFiles: Boolean = false,
    onDismiss: () -> Unit,
    onFolderSelected: (File) -> Unit
) {
    val context = LocalContext.current
    val initialDirectory = remember(initialDir) {
        when {
            initialDir.exists() && initialDir.isDirectory -> initialDir
            initialDir.exists() && initialDir.isFile && initialDir.parentFile?.isDirectory == true -> initialDir.parentFile!!
            else -> Environment.getExternalStorageDirectory()
        }
    }
    var currentDir by remember { mutableStateOf(initialDirectory) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var showNewFolderInput by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    fun hasStoragePerm(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    var hasStoragePermission by remember { mutableStateOf(hasStoragePerm()) }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasStoragePermission = hasStoragePerm()
        refreshTrigger++
    }

    val legacyPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasStoragePermission = hasStoragePerm()
        refreshTrigger++
    }

    val systemZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                var displayName = "source_archive.zip"
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                    }
                }
                if (!displayName.lowercase().endsWith(".zip")) {
                    displayName = "$displayName.zip"
                }
                val cacheFolder = File(context.cacheDir, "github_zip_imports").apply { mkdirs() }
                val destFile = File(cacheFolder, displayName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                if (destFile.exists() && destFile.length() > 0L) {
                    onFolderSelected(destFile)
                }
            } catch (_: Exception) {
            }
        }
    }

    val volumes = remember(context, refreshTrigger) { FileOperations.getStorageVolumes(context) }

    val subFolders = remember(currentDir, refreshTrigger) {
        try {
            currentDir.listFiles()
                ?.filter { it.isDirectory && it.canRead() }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    val zipFiles = remember(currentDir, refreshTrigger, showZipFiles) {
        if (!showZipFiles) emptyList()
        else try {
            currentDir.listFiles()
                ?.filter { it.isFile && it.canRead() && it.extension.equals("zip", ignoreCase = true) }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CharcoalSurface,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.78f)
                .widthIn(max = 520.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CharcoalSurfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = TextPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = currentDir.absolutePath,
                            color = CyanAccent,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { showNewFolderInput = !showNewFolderInput }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Tạo thư mục mới", tint = Color(0xFFFFA000))
                    }
                }

                // Storage permission prompt when not granted yet
                if (!hasStoragePermission) {
                    Surface(
                        color = ColorWarningAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ColorWarningAmber.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = ColorWarningAmber, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Chưa có quyền đọc tất cả tệp .zip / thư mục.",
                                color = TextPrimary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            TextButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        try {
                                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                                data = Uri.parse("package:${context.packageName}")
                                            }
                                            manageStorageLauncher.launch(intent)
                                        } catch (_: Exception) {
                                            manageStorageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                        }
                                    } else {
                                        legacyPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.READ_EXTERNAL_STORAGE,
                                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                                            )
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Cấp quyền", color = ColorWarningAmber, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        }
                    }
                }

                // Storage Volume Quick Switcher
                if (volumes.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        volumes.forEach { vol ->
                            FilterChip(
                                selected = currentDir.absolutePath == vol.path,
                                onClick = { currentDir = File(vol.path) },
                                label = { Text(vol.name, fontSize = 12.sp) },
                                leadingIcon = {
                                    Icon(
                                        if (vol.isRemovable) Icons.Default.SdCard else Icons.Default.PhoneAndroid,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                if (showNewFolderInput) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CharcoalSurfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newFolderName,
                            onValueChange = { newFolderName = it },
                            placeholder = { Text("Tên thư mục mới...", fontSize = 13.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val trimmed = newFolderName.trim()
                                if (trimmed.isNotEmpty()) {
                                    val target = File(currentDir, trimmed)
                                    if (target.mkdirs() || target.exists()) {
                                        currentDir = target
                                        newFolderName = ""
                                        showNewFolderInput = false
                                        refreshTrigger++
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                        ) {
                            Text("Tạo")
                        }
                    }
                }

                HorizontalDivider(color = DocumentsUIDivider)

                // Folder & ZIP List
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val parent = currentDir.parentFile
                    if (parent != null && parent.canRead()) {
                        item(key = "..") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { currentDir = parent }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.DriveFolderUpload, null, tint = Color(0xFFFFA000), modifier = Modifier.size(28.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Text("..", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("(Thư mục cha)", color = TextMuted, fontSize = 12.sp)
                            }
                            HorizontalDivider(color = DocumentsUIDivider, thickness = 0.5.dp)
                        }
                    }

                    if (subFolders.isEmpty() && zipFiles.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (showZipFiles) "Không có thư mục con hoặc tệp .zip" else "Không có thư mục con",
                                    color = TextMuted,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else {
                        items(subFolders, key = { it.absolutePath }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { currentDir = folder }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Folder, null, tint = Color(0xFFFFA000), modifier = Modifier.size(28.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.name,
                                        color = TextPrimary,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                            }
                            HorizontalDivider(color = DocumentsUIDivider, thickness = 0.5.dp, modifier = Modifier.padding(start = 56.dp))
                        }

                        items(zipFiles, key = { it.absolutePath }) { zipFile ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onFolderSelected(zipFile) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = ElectricBlue.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "ZIP",
                                            color = CyanAccent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = zipFile.name,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FileItem.formatBytes(zipFile.length())} • Chạm để chọn tệp .zip này",
                                        color = CyanAccent,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(Icons.Default.CheckCircleOutline, contentDescription = "Chọn tệp ZIP", tint = CyanAccent, modifier = Modifier.size(20.dp))
                            }
                            HorizontalDivider(color = DocumentsUIDivider, thickness = 0.5.dp, modifier = Modifier.padding(start = 56.dp))
                        }
                    }
                }

                HorizontalDivider(color = DocumentsUIDivider)

                // Footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showZipFiles) {
                        OutlinedButton(
                            onClick = { systemZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.FolderZip, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Chọn .ZIP hệ thống", color = CyanAccent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss) {
                            Text("HUỶ", color = TextMuted, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = { onFolderSelected(currentDir) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CHỌN THƯ MỤC NÀY", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun generateRandomPassword(length: Int): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#!"
    val rnd = SecureRandom()
    return (1..length).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
}
