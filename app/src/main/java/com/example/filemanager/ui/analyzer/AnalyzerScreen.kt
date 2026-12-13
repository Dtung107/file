package com.example.filemanager.ui.analyzer

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.filemanager.gamedata.GameDataExplorer
import com.example.filemanager.model.FileItem
import com.example.filemanager.model.FileType
import com.example.filemanager.ui.components.DarkPremiumBackdrop
import com.example.filemanager.ui.components.PremiumFeatureCard
import com.example.filemanager.ui.components.PremiumSectionHeader
import com.example.filemanager.utils.FileUtils
import com.example.filemanager.utils.HashUtils
import com.example.filemanager.utils.SafManager
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class ActiveToolView {
    data object None : ActiveToolView()
    data object StorageAnalyzer : ActiveToolView()
    data object HashAndCompare : ActiveToolView()
    data object DuplicateFinder : ActiveToolView()
    data object ApkPicker : ActiveToolView()
    data object DatabasePicker : ActiveToolView()
    data object HexPicker : ActiveToolView()
}

data class ToolItemDef(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val iconTint: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyzerScreen(
    currentDirectory: File,
    onBack: () -> Unit,
    onOpenHexViewer: (File) -> Unit,
    onOpenApkInspector: (File) -> Unit = {},
    onOpenDatabaseViewer: (File) -> Unit = {},
    onOpenGameData: () -> Unit = {},
    onOpenFile: (File) -> Unit = {},
    onOpenFolderInExplorer: (File) -> Unit = {},
    activeSubView: ActiveToolView? = null,
    onActiveSubViewChange: ((ActiveToolView) -> Unit)? = null,
    selectedStorageCategory: FileType? = null,
    onSelectedStorageCategoryChange: ((FileType?) -> Unit)? = null,
    selectedFolderPath: String? = null,
    onSelectedFolderPathChange: ((String?) -> Unit)? = null,
    cachedStorageSnapshot: StorageScanSnapshot? = null,
    onStorageSnapshotUpdated: ((StorageScanSnapshot) -> Unit)? = null
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var internalSubView by remember { mutableStateOf<ActiveToolView>(ActiveToolView.None) }
    var internalSelectedCategory by remember { mutableStateOf<FileType?>(null) }

    val currentSubView = activeSubView ?: internalSubView
    val currentCategory = if (onSelectedStorageCategoryChange != null) selectedStorageCategory else internalSelectedCategory

    val updateSubView: (ActiveToolView) -> Unit = { target ->
        if (onActiveSubViewChange != null) {
            onActiveSubViewChange(target)
        } else {
            internalSubView = target
        }
    }
    val updateCategory: (FileType?) -> Unit = { target ->
        if (onSelectedStorageCategoryChange != null) {
            onSelectedStorageCategoryChange(target)
        } else {
            internalSelectedCategory = target
        }
    }

    BackHandler(enabled = currentSubView != ActiveToolView.None) {
        if (currentSubView == ActiveToolView.StorageAnalyzer && currentCategory != null) {
            updateCategory(null)
        } else {
            updateCategory(null)
            updateSubView(ActiveToolView.None)
        }
    }

    val tools = remember {
        listOf(
            ToolItemDef("storage", "Phân tích bộ nhớ", "Thống kê dung lượng, xem tệp theo thẻ & đường dẫn chi tiết", Icons.Default.PieChart, CyanAccent),
            ToolItemDef("apk", "Trình kiểm tra APK", "Phân tích package, version, permissions, signatures", Icons.Default.Android, ColorSuccessGreen),
            ToolItemDef("db", "Trình xem Database", "Duyệt bảng, cấu trúc schema và truy vấn SQLite", Icons.Default.Storage, GoldAccent),
            ToolItemDef("hex", "Trình xem Hex", "Xem và chỉnh sửa nhị phân chi tiết từng byte", Icons.Default.Code, CyanGlow),
            ToolItemDef("game", "Trình xem dữ liệu Game", "Phân tích OBB, PAK, Asset, Entropy và cấu trúc game", Icons.Default.SportsEsports, VioletGlow),
            ToolItemDef("hash", "Tính toán & so sánh Hash", "Tính MD5, SHA-1, SHA-256 và so sánh 2 tệp", Icons.Default.Fingerprint, ElectricBlue),
            ToolItemDef("duplicates", "Tìm tệp trùng lặp", "Quét nhanh các tệp có nội dung giống nhau bằng SHA-256", Icons.Default.Difference, GoldAccent)
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    val titleText = when (currentSubView) {
                        ActiveToolView.None -> "Công cụ kỹ thuật"
                        ActiveToolView.StorageAnalyzer -> {
                            if (currentCategory != null) {
                                val meta = storageCategoryMeta(currentCategory)
                                "${meta.title} (${meta.code})"
                            } else {
                                "Phân tích bộ nhớ"
                            }
                        }
                        ActiveToolView.HashAndCompare -> "Tính toán & so sánh Hash"
                        ActiveToolView.DuplicateFinder -> "Tìm tệp trùng lặp"
                        ActiveToolView.ApkPicker -> "Chọn APK kiểm tra"
                        ActiveToolView.DatabasePicker -> "Chọn Database xem"
                        ActiveToolView.HexPicker -> "Chọn tệp xem Hex"
                    }
                    Text(
                        text = titleText,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (currentSubView == ActiveToolView.StorageAnalyzer && currentCategory != null) {
                                updateCategory(null)
                            } else if (currentSubView != ActiveToolView.None) {
                                updateCategory(null)
                                updateSubView(ActiveToolView.None)
                            } else {
                                onBack()
                            }
                        },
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
            when (currentSubView) {
                ActiveToolView.None -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            PremiumSectionHeader(
                                title = "BỘ CÔNG CỤ CHUYÊN SÂU",
                                accentColor = VioletGlow
                            )
                        }
                        items(tools) { item ->
                            PremiumFeatureCard(
                                title = item.title,
                                subtitle = item.description,
                                icon = item.icon,
                                accentColor = item.iconTint
                            ) {
                                when (item.id) {
                                    "storage" -> {
                                        updateCategory(null)
                                        onSelectedFolderPathChange?.invoke(null)
                                        updateSubView(ActiveToolView.StorageAnalyzer)
                                    }
                                    "apk" -> updateSubView(ActiveToolView.ApkPicker)
                                    "db" -> updateSubView(ActiveToolView.DatabasePicker)
                                    "hex" -> updateSubView(ActiveToolView.HexPicker)
                                    "game" -> onOpenGameData()
                                    "hash" -> updateSubView(ActiveToolView.HashAndCompare)
                                    "duplicates" -> updateSubView(ActiveToolView.DuplicateFinder)
                                }
                            }
                        }
                    }
                }

                ActiveToolView.StorageAnalyzer -> {
                    StorageAnalyzerSubView(
                        currentDirectory = currentDirectory,
                        selectedCategory = currentCategory,
                        onSelectCategory = { updateCategory(it) },
                        onOpenFile = onOpenFile,
                        onOpenFolderInExplorer = onOpenFolderInExplorer,
                        snackbarHostState = snackbarHostState,
                        cachedSnapshot = cachedStorageSnapshot,
                        onSnapshotUpdated = onStorageSnapshotUpdated,
                        selectedFolderPath = selectedFolderPath,
                        onSelectedFolderPathChange = onSelectedFolderPathChange
                    )
                }

                ActiveToolView.HashAndCompare -> {
                    HashAndCompareSubView(
                        currentDirectory = currentDirectory,
                        snackbarHostState = snackbarHostState
                    )
                }

                ActiveToolView.DuplicateFinder -> {
                    DuplicateFinderSubView(currentDirectory = currentDirectory)
                }

                ActiveToolView.ApkPicker -> {
                    FilePickerSubView(
                        currentDirectory = currentDirectory,
                        filter = { it.name.endsWith(".apk", ignoreCase = true) },
                        emptyMsg = "Không tìm thấy tệp .apk trong thư mục hiện tại",
                        accentColor = ColorSuccessGreen,
                        onFileSelected = { onOpenApkInspector(it) }
                    )
                }

                ActiveToolView.DatabasePicker -> {
                    FilePickerSubView(
                        currentDirectory = currentDirectory,
                        filter = {
                            val ext = FileUtils.getExtension(it.name).lowercase()
                            ext in setOf("db", "sqlite", "sqlite3")
                        },
                        emptyMsg = "Không tìm thấy tệp .db, .sqlite trong thư mục hiện tại",
                        accentColor = GoldAccent,
                        onFileSelected = { onOpenDatabaseViewer(it) }
                    )
                }

                ActiveToolView.HexPicker -> {
                    FilePickerSubView(
                        currentDirectory = currentDirectory,
                        filter = { it.isFile },
                        emptyMsg = "Không có tệp nào trong thư mục hiện tại",
                        accentColor = CyanGlow,
                        onFileSelected = { onOpenHexViewer(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HashAndCompareSubView(currentDirectory: File, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedSafUri by remember { mutableStateOf<Uri?>(null) }
    var selectedSafMeta by remember { mutableStateOf<SafManager.SafDocumentMeta?>(null) }
    var hashProgress by remember { mutableFloatStateOf(0f) }
    var isCalculating by remember { mutableStateOf(false) }
    var calculatedHashes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    val safFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedFile = null
            selectedSafUri = uri
            calculatedHashes = emptyMap()
            coroutineScope.launch {
                selectedSafMeta = withContext(Dispatchers.IO) {
                    SafManager.querySingleDocumentInfo(context, uri)
                }
            }
        }
    }

    val fileList = remember(currentDirectory) {
        currentDirectory.listFiles()?.filter { it.isFile } ?: emptyList()
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedButton(
                onClick = { safFileLauncher.launch(arrayOf("*/*")) },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Chọn tệp bất kỳ qua SAF", color = CyanAccent, fontWeight = FontWeight.SemiBold)
            }

            if (selectedSafUri != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = CyanAccent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = selectedSafMeta?.displayName ?: selectedSafUri.toString(),
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.sp
                        )
                        Text(FileItem.formatBytes(selectedSafMeta?.size ?: 0L), color = TextMuted, fontSize = 11.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text("Hoặc chọn tệp trong thư mục hiện tại:", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(6.dp))

            if (fileList.isEmpty()) {
                Text("Thư mục hiện tại không có tệp nào", color = TextMuted)
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 160.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(fileList) { f ->
                        val isSelected = f == selectedFile && selectedSafUri == null
                        Surface(
                            color = if (isSelected) CyanAccent.copy(alpha = 0.16f) else CharcoalSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (isSelected) CyanAccent.copy(alpha = 0.6f) else CharcoalSurfaceHighlight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedSafUri = null
                                    selectedSafMeta = null
                                    selectedFile = f
                                    calculatedHashes = emptyMap()
                                }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(f.name, color = TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                Text(FileItem.formatBytes(f.length()), color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        if (selectedFile != null || selectedSafUri != null) {
            item {
                Button(
                    onClick = {
                        isCalculating = true
                        coroutineScope.launch {
                            val safUri = selectedSafUri
                            val res = if (safUri != null) {
                                HashUtils.calculateAllHashes(
                                    context = context,
                                    uri = safUri,
                                    totalBytesHint = selectedSafMeta?.size ?: 0L
                                ) { p -> hashProgress = p }
                            } else {
                                val f = selectedFile!!
                                HashUtils.calculateAllHashes(f) { p -> hashProgress = p }
                            }
                            if (res.isSuccess) {
                                calculatedHashes = res.getOrNull() ?: emptyMap()
                            } else {
                                snackbarHostState.showSnackbar("Lỗi: ${res.exceptionOrNull()?.message}")
                            }
                            isCalculating = false
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black),
                    enabled = !isCalculating
                ) {
                    Text(if (isCalculating) "Đang tính..." else "Bắt đầu tính Hash", fontWeight = FontWeight.Bold)
                }

                if (isCalculating) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { hashProgress }, modifier = Modifier.fillMaxWidth(), color = CyanAccent)
                }
            }
        }

        if (calculatedHashes.isNotEmpty()) {
            calculatedHashes.forEach { (algo, hash) ->
                item {
                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(algo, fontWeight = FontWeight.Bold, color = GoldAccent, fontSize = 12.sp)
                                Text(hash, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextPrimary)
                            }
                            IconButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(hash))
                                    coroutineScope.launch { snackbarHostState.showSnackbar("Đã sao chép $algo!") }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép", tint = CyanAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateFinderSubView(currentDirectory: File) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var duplicateGroups by remember { mutableStateOf<Map<String, List<Pair<String, Long>>>>(emptyMap()) }
    var isScanning by remember { mutableStateOf(false) }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            SafManager.takePersistableUriPermission(context, treeUri)
            isScanning = true
            coroutineScope.launch {
                val safFiles = SafManager.collectSafFilesRecursive(context, treeUri, maxDepth = 5, maxFiles = 300)
                val grouped = withContext(Dispatchers.IO) {
                    val bySize = safFiles.groupBy { it.size }.filterValues { it.size > 1 }
                    val byHash = mutableMapOf<String, MutableList<Pair<String, Long>>>()
                    for ((size, group) in bySize) {
                        for (sf in group) {
                            val sha = HashUtils.calculateAllHashes(context, sf.uri, size)
                                .getOrNull()?.get("SHA-256") ?: continue
                            byHash.getOrPut(sha) { mutableListOf() }.add(sf.name to sf.size)
                        }
                    }
                    byHash.filterValues { it.size > 1 }
                }
                duplicateGroups = grouped
                isScanning = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tìm tệp trùng lặp trong thư mục hiện tại hoặc qua SAF:", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    isScanning = true
                    coroutineScope.launch {
                        val files = withContext(Dispatchers.IO) {
                            currentDirectory.listFiles()?.filter { it.isFile } ?: emptyList()
                        }
                        val map = withContext(Dispatchers.IO) {
                            GameDataExplorer.findDuplicatesByHash(files)
                                .mapValues { (_, list) -> list.map { it.name to it.length() } }
                        }
                        duplicateGroups = map
                        isScanning = false
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                enabled = !isScanning
            ) {
                Text(if (isScanning) "Đang quét..." else "Quét thư mục", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }

            OutlinedButton(
                onClick = { safTreeLauncher.launch(null) },
                enabled = !isScanning,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.FolderShared, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Quét SAF", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }

        if (isScanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = GoldAccent)
        } else if (duplicateGroups.isNotEmpty()) {
            Text("Phát hiện ${duplicateGroups.size} nhóm tệp giống hệt nhau:", color = TextPrimary, fontSize = 13.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                duplicateGroups.forEach { (hash, files) ->
                    item {
                        Surface(
                            color = CharcoalSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("SHA-256: ${hash.take(16)}...", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = CyanAccent)
                                Spacer(modifier = Modifier.height(4.dp))
                                files.forEach { (name, size) ->
                                    Text("• $name (${FileItem.formatBytes(size)})", color = TextPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Text("Chưa phát hiện tệp trùng lặp nào", color = TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FilePickerSubView(
    currentDirectory: File,
    filter: (File) -> Boolean,
    emptyMsg: String,
    accentColor: Color,
    onFileSelected: (File) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val safPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val cached = SafManager.materializeSafUriToCache(context, uri).getOrNull()
                if (cached != null) {
                    onFileSelected(cached)
                }
            }
        }
    }

    val files = remember(currentDirectory) {
        currentDirectory.listFiles()?.filter(filter) ?: emptyList()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedButton(
            onClick = { safPickerLauncher.launch(arrayOf("*/*")) },
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Chọn tệp từ thiết bị qua SAF", color = accentColor, fontWeight = FontWeight.SemiBold)
        }

        if (files.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(emptyMsg, color = TextMuted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(files) { f ->
                    PremiumFeatureCard(
                        title = f.name,
                        subtitle = "${FileItem.formatBytes(f.length())} • ${FileItem.formatDate(f.lastModified())}",
                        icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                        accentColor = accentColor
                    ) {
                        onFileSelected(f)
                    }
                }
            }
        }
    }
}
