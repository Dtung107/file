package com.example.filemanager.ui.analyzer

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.filemanager.model.FileItem
import com.example.filemanager.model.FileType
import com.example.filemanager.ui.components.PremiumSectionHeader
import com.example.filemanager.utils.FileUtils
import com.example.filemanager.utils.SafManager
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StorageCategoryMeta(
    val type: FileType,
    val title: String,
    val code: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color
)

data class AnalyzedStorageFile(
    val file: File,
    val fileType: FileType,
    val size: Long,
    val lastModified: Long,
    val parentFolderPath: String,
    val relativeFolderLabel: String,
    val memoryGuideBreadcrumbs: String,
    val safUri: Uri? = null
)

data class CategoryFolderBucket(
    val folderPath: String,
    val relativeLabel: String,
    val fileCount: Int,
    val totalBytes: Long
)

data class StorageCategorySummary(
    val meta: StorageCategoryMeta,
    val files: List<AnalyzedStorageFile>,
    val totalBytes: Long,
    val folderBuckets: List<CategoryFolderBucket>
)

data class StorageScanSnapshot(
    val root: File,
    val rootDisplayLabel: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val scannedFolders: Int,
    val categories: List<StorageCategorySummary>,
    val safTreeUri: Uri? = null
)

fun storageCategoryMeta(type: FileType): StorageCategoryMeta = when (type) {
    FileType.IMAGE -> StorageCategoryMeta(
        type = type,
        title = "Hình ảnh",
        code = "IMAGE",
        description = "JPG, PNG, WEBP, GIF, HEIC, SVG",
        icon = Icons.Default.Image,
        accentColor = Color(0xFFF472B6)
    )
    FileType.VIDEO -> StorageCategoryMeta(
        type = type,
        title = "Video",
        code = "VIDEO",
        description = "MP4, MKV, AVI, MOV, WEBM",
        icon = Icons.Default.VideoFile,
        accentColor = ElectricBlue
    )
    FileType.AUDIO -> StorageCategoryMeta(
        type = type,
        title = "Âm thanh",
        code = "AUDIO",
        description = "MP3, WAV, FLAC, AAC, M4A, OGG",
        icon = Icons.Default.AudioFile,
        accentColor = VioletGlow
    )
    FileType.ARCHIVE -> StorageCategoryMeta(
        type = type,
        title = "Tệp nén",
        code = "ARCHIVE",
        description = "ZIP, 7Z, RAR, TAR, GZ",
        icon = Icons.Default.FolderZip,
        accentColor = GoldAccent
    )
    FileType.APK -> StorageCategoryMeta(
        type = type,
        title = "Gói cài đặt APK",
        code = "APK",
        description = "APK, XAPK, APKS, APKM",
        icon = Icons.Default.Android,
        accentColor = ColorSuccessGreen
    )
    FileType.DOCUMENT -> StorageCategoryMeta(
        type = type,
        title = "Tài liệu",
        code = "DOCUMENT",
        description = "PDF, DOC, XLS, PPT, EPUB",
        icon = Icons.Default.Description,
        accentColor = CyanAccent
    )
    FileType.TEXT_CODE -> StorageCategoryMeta(
        type = type,
        title = "Văn bản & Mã nguồn",
        code = "TEXT_CODE",
        description = "TXT, JSON, XML, LOG, HTML, Code",
        icon = Icons.Default.Code,
        accentColor = CyanGlow
    )
    FileType.GAME_DATA -> StorageCategoryMeta(
        type = type,
        title = "Dữ liệu Game",
        code = "GAME_DATA",
        description = "OBB, PAK, ASSET, UNITY3D, SAVE",
        icon = Icons.Default.SportsEsports,
        accentColor = VioletGlow
    )
    FileType.DATABASE -> StorageCategoryMeta(
        type = type,
        title = "Cơ sở dữ liệu",
        code = "DATABASE",
        description = "SQLITE, DB, SQLITEDB",
        icon = Icons.Default.Storage,
        accentColor = ColorWarningAmber
    )
    FileType.BINARY -> StorageCategoryMeta(
        type = type,
        title = "Tệp nhị phân",
        code = "BINARY",
        description = "BIN, DEX, SO, DLL, EXE",
        icon = Icons.Default.Memory,
        accentColor = ColorOrangeBadge
    )
    FileType.UNKNOWN, FileType.FOLDER -> StorageCategoryMeta(
        type = FileType.UNKNOWN,
        title = "Tệp khác",
        code = "UNKNOWN",
        description = "Các định dạng tệp khác",
        icon = Icons.AutoMirrored.Filled.InsertDriveFile,
        accentColor = TextSecondary
    )
}

fun formatRootDisplayLabel(root: File): String {
    val extPath = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
    val deviceModel = Build.MODEL.orEmpty().trim()
    return when {
        extPath != null && root.absolutePath == extPath -> {
            if (deviceModel.isNotEmpty()) "Bộ nhớ trong ($deviceModel)" else "Bộ nhớ trong"
        }
        root.name == "0" && root.absolutePath.endsWith("/emulated/0") -> {
            if (deviceModel.isNotEmpty()) "Bộ nhớ trong ($deviceModel)" else "Bộ nhớ trong"
        }
        root.name.isNotBlank() -> root.name
        else -> root.absolutePath
    }
}

fun formatMemoryGuidePath(root: File, file: File): Pair<String, String> {
    val rootLabel = formatRootDisplayLabel(root)
    val parent = file.parentFile
    val rootPath = root.absolutePath.trimEnd('/')
    val parentPath = parent?.absolutePath?.trimEnd('/') ?: rootPath
    val relativeFolder = when {
        parentPath == rootPath -> ""
        parentPath.startsWith("$rootPath/") -> parentPath.removePrefix("$rootPath/")
        else -> parentPath
    }
    val relativeLabel = if (relativeFolder.isBlank()) "Thư mục gốc" else relativeFolder
    val breadcrumbs = if (relativeFolder.isBlank()) {
        rootLabel
    } else {
        "$rootLabel › ${relativeFolder.replace("/", " › ")}"
    }
    return Pair(relativeLabel, breadcrumbs)
}

fun scanStorageDirectory(
    root: File,
    maxDepth: Int = 8,
    includeHidden: Boolean = false
): StorageScanSnapshot {
    val rootLabel = formatRootDisplayLabel(root)
    if (!root.exists() || !root.isDirectory || !root.canRead()) {
        return StorageScanSnapshot(
            root = root,
            rootDisplayLabel = rootLabel,
            totalFiles = 0,
            totalBytes = 0L,
            scannedFolders = 0,
            categories = emptyList()
        )
    }

    val grouped = mutableMapOf<FileType, MutableList<AnalyzedStorageFile>>()
    val visitedCanonicalDirs = HashSet<String>()
    var folderCount = 0
    var totalFiles = 0
    var totalBytes = 0L

    val queue = ArrayDeque<Pair<File, Int>>()
    queue.addLast(root to 0)

    while (queue.isNotEmpty()) {
        val (dir, depth) = queue.removeFirst()
        val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        if (!visitedCanonicalDirs.add(canonical)) continue
        folderCount++

        val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
        for (child in children) {
            if (!includeHidden && child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (depth < maxDepth && child.canRead()) {
                    queue.addLast(child to (depth + 1))
                }
            } else if (child.isFile) {
                val detectedType = FileUtils.detectFileType(child).let {
                    if (it == FileType.FOLDER) FileType.UNKNOWN else it
                }
                val fileSize = child.length().coerceAtLeast(0L)
                val parentPath = child.parentFile?.absolutePath ?: root.absolutePath
                val (relativeFolderLabel, breadcrumbs) = formatMemoryGuidePath(root, child)
                grouped.getOrPut(detectedType) { mutableListOf() }.add(
                    AnalyzedStorageFile(
                        file = child,
                        fileType = detectedType,
                        size = fileSize,
                        lastModified = child.lastModified(),
                        parentFolderPath = parentPath,
                        relativeFolderLabel = relativeFolderLabel,
                        memoryGuideBreadcrumbs = breadcrumbs
                    )
                )
                totalFiles++
                totalBytes += fileSize
            }
        }
    }

    val summaries = grouped.entries.map { (type, rawFiles) ->
        val sortedFiles = rawFiles.sortedWith(
            compareByDescending<AnalyzedStorageFile> { it.size }.thenBy { it.file.name.lowercase() }
        )
        val catBytes = sortedFiles.sumOf { it.size }
        val buckets = sortedFiles
            .groupBy { it.parentFolderPath }
            .map { (folderPath, bucketFiles) ->
                CategoryFolderBucket(
                    folderPath = folderPath,
                    relativeLabel = bucketFiles.first().relativeFolderLabel,
                    fileCount = bucketFiles.size,
                    totalBytes = bucketFiles.sumOf { it.size }
                )
            }
            .sortedByDescending { it.totalBytes }

        StorageCategorySummary(
            meta = storageCategoryMeta(type),
            files = sortedFiles,
            totalBytes = catBytes,
            folderBuckets = buckets
        )
    }.sortedWith(compareByDescending<StorageCategorySummary> { it.totalBytes }.thenByDescending { it.files.size })

    return StorageScanSnapshot(
        root = root,
        rootDisplayLabel = rootLabel,
        totalFiles = totalFiles,
        totalBytes = totalBytes,
        scannedFolders = folderCount,
        categories = summaries
    )
}

suspend fun scanSafStorageTree(
    context: Context,
    treeUri: Uri,
    fallbackRoot: File,
    includeHidden: Boolean = false
): StorageScanSnapshot = withContext(Dispatchers.IO) {
    val rootDocUri = SafManager.buildTreeRootDocumentUri(treeUri)
    val rootLabel = SafManager.queryDocumentDisplayName(context, rootDocUri) ?: "Thư mục SAF"
    val collected = SafManager.collectSafFilesRecursive(
        context = context,
        treeUri = treeUri,
        folderDocUri = rootDocUri,
        includeHidden = includeHidden,
        maxDepth = 6,
        maxFiles = 800
    )

    val grouped = mutableMapOf<FileType, MutableList<AnalyzedStorageFile>>()
    val folderPaths = mutableSetOf<String>()
    var totalBytes = 0L

    for (sf in collected) {
        val ext = FileUtils.getExtension(sf.name)
        val detectedType = FileUtils.detectFileTypeByExtension(ext).let {
            if (it == FileType.FOLDER) FileType.UNKNOWN else it
        }
        val relFolder = sf.relativeFolderPath
        folderPaths.add(relFolder)
        val breadcrumbs = "$rootLabel › ${relFolder.replace("/", " › ")}"
        grouped.getOrPut(detectedType) { mutableListOf() }.add(
            AnalyzedStorageFile(
                file = File(relFolder, sf.name),
                fileType = detectedType,
                size = sf.size,
                lastModified = sf.lastModified,
                parentFolderPath = relFolder,
                relativeFolderLabel = relFolder,
                memoryGuideBreadcrumbs = breadcrumbs,
                safUri = sf.uri
            )
        )
        totalBytes += sf.size
    }

    val summaries = grouped.entries.map { (type, rawFiles) ->
        val sortedFiles = rawFiles.sortedWith(
            compareByDescending<AnalyzedStorageFile> { it.size }.thenBy { it.file.name.lowercase() }
        )
        val catBytes = sortedFiles.sumOf { it.size }
        val buckets = sortedFiles
            .groupBy { it.parentFolderPath }
            .map { (folderPath, bucketFiles) ->
                CategoryFolderBucket(
                    folderPath = folderPath,
                    relativeLabel = bucketFiles.first().relativeFolderLabel,
                    fileCount = bucketFiles.size,
                    totalBytes = bucketFiles.sumOf { it.size }
                )
            }
            .sortedByDescending { it.totalBytes }

        StorageCategorySummary(
            meta = storageCategoryMeta(type),
            files = sortedFiles,
            totalBytes = catBytes,
            folderBuckets = buckets
        )
    }.sortedWith(compareByDescending<StorageCategorySummary> { it.totalBytes }.thenByDescending { it.files.size })

    StorageScanSnapshot(
        root = fallbackRoot,
        rootDisplayLabel = "$rootLabel (SAF)",
        totalFiles = collected.size,
        totalBytes = totalBytes,
        scannedFolders = folderPaths.size.coerceAtLeast(1),
        categories = summaries,
        safTreeUri = treeUri
    )
}

@Composable
internal fun StorageAnalyzerSubView(
    currentDirectory: File,
    selectedCategory: FileType?,
    onSelectCategory: (FileType?) -> Unit,
    onOpenFile: (File) -> Unit,
    onOpenFolderInExplorer: (File) -> Unit,
    snackbarHostState: SnackbarHostState,
    cachedSnapshot: StorageScanSnapshot? = null,
    onSnapshotUpdated: ((StorageScanSnapshot) -> Unit)? = null,
    selectedFolderPath: String? = null,
    onSelectedFolderPathChange: ((String?) -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scanRoot = remember(currentDirectory) {
        if (currentDirectory.exists() && currentDirectory.isDirectory) {
            currentDirectory
        } else {
            runCatching { Environment.getExternalStorageDirectory() }.getOrElse { currentDirectory }
        }
    }

    var includeHidden by remember { mutableStateOf(false) }
    var activeSafTreeUri by remember { mutableStateOf<Uri?>(cachedSnapshot?.safTreeUri) }
    val matchingCached = remember(cachedSnapshot, scanRoot) {
        cachedSnapshot?.takeIf { it.safTreeUri != null || it.root.absolutePath == scanRoot.absolutePath }
    }
    var isScanning by remember(scanRoot) { mutableStateOf(matchingCached == null) }
    var localSnapshot by remember(scanRoot) {
        mutableStateOf(
            matchingCached ?: StorageScanSnapshot(
                root = scanRoot,
                rootDisplayLabel = formatRootDisplayLabel(scanRoot),
                totalFiles = 0,
                totalBytes = 0L,
                scannedFolders = 0,
                categories = emptyList()
            )
        )
    }

    var internalSelectedFolderPath by remember(selectedCategory) { mutableStateOf<String?>(null) }
    val activeFolderPath = if (onSelectedFolderPathChange != null) selectedFolderPath else internalSelectedFolderPath
    val updateFolderPath: (String?) -> Unit = { path ->
        if (onSelectedFolderPathChange != null) {
            onSelectedFolderPathChange(path)
        } else {
            internalSelectedFolderPath = path
        }
    }

    fun runScan(safUriOverride: Uri? = activeSafTreeUri) {
        isScanning = true
        coroutineScope.launch {
            val result = if (safUriOverride != null) {
                scanSafStorageTree(
                    context = context,
                    treeUri = safUriOverride,
                    fallbackRoot = scanRoot,
                    includeHidden = includeHidden
                )
            } else {
                withContext(Dispatchers.IO) {
                    scanStorageDirectory(root = scanRoot, maxDepth = 8, includeHidden = includeHidden)
                }
            }
            localSnapshot = result
            onSnapshotUpdated?.invoke(result)
            isScanning = false
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            SafManager.takePersistableUriPermission(context, uri)
            activeSafTreeUri = uri
            runScan(uri)
        }
    }

    LaunchedEffect(scanRoot, includeHidden) {
        if (matchingCached != null && !includeHidden) {
            localSnapshot = matchingCached
            isScanning = false
        } else {
            runScan(activeSafTreeUri)
        }
    }

    val activeSummary = remember(localSnapshot, selectedCategory) {
        selectedCategory?.let { type ->
            localSnapshot.categories.find { it.meta.type == type }
                ?: StorageCategorySummary(
                    meta = storageCategoryMeta(type),
                    files = emptyList(),
                    totalBytes = 0L,
                    folderBuckets = emptyList()
                )
        }
    }

    if (activeSummary != null) {
        CategoryFilesDetailView(
            snapshot = localSnapshot,
            summary = activeSummary,
            selectedFolderPath = activeFolderPath,
            onSelectedFolderPathChange = updateFolderPath,
            onOpenFile = onOpenFile,
            onOpenFolderInExplorer = onOpenFolderInExplorer,
            snackbarHostState = snackbarHostState
        )
    } else {
        StorageCategoryOverview(
            snapshot = localSnapshot,
            isScanning = isScanning,
            includeHidden = includeHidden,
            onToggleHidden = {
                includeHidden = !includeHidden
            },
            onRefresh = { runScan(activeSafTreeUri) },
            onPickSafFolder = { safFolderLauncher.launch(null) },
            onSelectCategory = {
                updateFolderPath(null)
                onSelectCategory(it)
            },
            onOpenRootInExplorer = { onOpenFolderInExplorer(localSnapshot.root) }
        )
    }
}

@Composable
private fun StorageCategoryOverview(
    snapshot: StorageScanSnapshot,
    isScanning: Boolean,
    includeHidden: Boolean,
    onToggleHidden: () -> Unit,
    onRefresh: () -> Unit,
    onPickSafFolder: () -> Unit,
    onSelectCategory: (FileType) -> Unit,
    onOpenRootInExplorer: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CyanAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.45f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PieChart, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(22.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = snapshot.rootDisplayLabel,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${snapshot.totalFiles} tệp • ${snapshot.scannedFolders} thư mục • ${FileItem.formatBytes(snapshot.totalBytes)}",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("storage_analyzer_rescan_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Quét lại bộ nhớ", tint = CyanAccent)
                    }
                }

                Surface(
                    color = ObsidianDeep,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenRootInExplorer)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Đường dẫn bộ nhớ đang phân tích:",
                                color = TextMuted,
                                fontSize = 10.5.sp
                            )
                    Text(
                        text = snapshot.safTreeUri?.toString() ?: snapshot.root.absolutePath,
                        color = CyanGlow,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Mở thư mục gốc",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPickSafFolder,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("storage_analyzer_pick_saf_button")
            ) {
                Icon(Icons.Default.FolderShared, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Quét thư mục (SAF)", color = ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            FilterChip(
                selected = includeHidden,
                onClick = onToggleHidden,
                label = {
                    Text(
                        text = if (includeHidden) "Ẩn (.) Đang bật" else "Hiện mục ẩn (.)",
                        fontSize = 11.sp
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = VioletGlow.copy(alpha = 0.22f),
                    selectedLabelColor = TextPrimary
                )
            )
        }
    }
}

Spacer(modifier = Modifier.height(12.dp))

if (isScanning) {
    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Đang quét toàn bộ thư mục và phân loại tệp...",
                color = TextPrimary,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyanAccent)
        }
    }
} else if (snapshot.categories.isEmpty()) {
    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.FolderOff, contentDescription = null, tint = TextMuted, modifier = Modifier.size(34.dp))
            Text(
                text = "Chưa tìm thấy tệp nào trong thư mục này",
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Text(
                text = "Chọn một thư mục thiết bị qua Storage Access Framework (SAF) để phân tích dung lượng.",
                color = TextSecondary,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onPickSafFolder,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.FolderShared, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Chọn thư mục qua SAF", fontWeight = FontWeight.Bold)
            }
        }
    }
        } else {
            val total = snapshot.totalBytes.coerceAtLeast(1L)
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("storage_category_list"),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    PremiumSectionHeader(
                        title = "DANH MỤC TỆP TRONG BỘ NHỚ (${snapshot.categories.size})",
                        accentColor = CyanAccent
                    )
                }
                items(snapshot.categories, key = { it.meta.type.name }) { summary ->
                    val percent = (summary.totalBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val topBucket = summary.folderBuckets.firstOrNull()
                    val accent = summary.meta.accentColor

                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.36f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectCategory(summary.meta.type) }
                            .testTag("storage_category_${summary.meta.code.lowercase()}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = accent.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, accent.copy(alpha = 0.48f)),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            summary.meta.icon,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(11.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = summary.meta.title,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = accent.copy(alpha = 0.16f),
                                            border = BorderStroke(0.8.dp, accent.copy(alpha = 0.45f))
                                        ) {
                                            Text(
                                                text = summary.meta.code,
                                                color = accent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${summary.files.size} tệp • ${summary.folderBuckets.size} thư mục • ${summary.meta.description}",
                                        color = TextSecondary,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = FileItem.formatBytes(summary.totalBytes),
                                        color = accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                    Text(
                                        text = "${(percent * 100).toInt()}%",
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Xem chi tiết ${summary.meta.title}",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (topBucket != null) {
                                Text(
                                    text = "Vị trí chính: ${topBucket.relativeLabel} (${topBucket.fileCount} tệp • ${FileItem.formatBytes(topBucket.totalBytes)})",
                                    color = CyanGlow.copy(alpha = 0.9f),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            LinearProgressIndicator(
                                progress = { percent },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = accent,
                                trackColor = CharcoalSurfaceHighlight
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilesDetailView(
    snapshot: StorageScanSnapshot,
    summary: StorageCategorySummary,
    selectedFolderPath: String?,
    onSelectedFolderPathChange: (String?) -> Unit,
    onOpenFile: (File) -> Unit,
    onOpenFolderInExplorer: (File) -> Unit,
    snackbarHostState: SnackbarHostState
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    val accent = summary.meta.accentColor

    val openAnalyzedFile: (AnalyzedStorageFile) -> Unit = { item ->
        val safUri = item.safUri
        if (safUri != null) {
            coroutineScope.launch {
                val cached = SafManager.materializeSafUriToCache(context, safUri, item.file.name).getOrNull()
                if (cached != null) {
                    onOpenFile(cached)
                } else {
                    snackbarHostState.showSnackbar("Không thể đọc tệp SAF")
                }
            }
        } else {
            onOpenFile(item.file)
        }
    }

    var searchQuery by remember(summary.meta.type) { mutableStateOf("") }
    var detailInfoItem by remember { mutableStateOf<AnalyzedStorageFile?>(null) }

    val filteredFiles = remember(summary.files, searchQuery, selectedFolderPath) {
        summary.files.filter { item ->
            val matchesFolder = selectedFolderPath == null || item.parentFolderPath == selectedFolderPath
            val matchesQuery = searchQuery.isBlank() ||
                item.file.name.contains(searchQuery, ignoreCase = true) ||
                item.file.absolutePath.contains(searchQuery, ignoreCase = true) ||
                item.memoryGuideBreadcrumbs.contains(searchQuery, ignoreCase = true)
            matchesFolder && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .testTag("storage_category_files_list"),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Slim category summary header
        item {
            Surface(
                color = CharcoalSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = accent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(summary.meta.icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${summary.files.size} tệp • ${summary.folderBuckets.size} thư mục • ${FileItem.formatBytes(summary.totalBytes)}",
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                        Text(
                            text = "Gốc: ${snapshot.root.absolutePath}",
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Filter search box
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Lọc theo tên tệp hoặc đường dẫn...", color = TextMuted, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = accent) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Xóa tìm kiếm", tint = TextMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = CharcoalSurfaceHighlight,
                    focusedContainerColor = CharcoalSurface,
                    unfocusedContainerColor = CharcoalSurface,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("storage_category_search_input")
            )
        }

        // Folder path breakdown filter chips
        if (summary.folderBuckets.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedFolderPath == null,
                            onClick = { onSelectedFolderPathChange(null) },
                            label = {
                                Text("Tất cả (${summary.files.size})", fontSize = 11.5.sp)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent.copy(alpha = 0.2f),
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                    items(summary.folderBuckets, key = { it.folderPath }) { bucket ->
                        FilterChip(
                            selected = selectedFolderPath == bucket.folderPath,
                            onClick = {
                                onSelectedFolderPathChange(if (selectedFolderPath == bucket.folderPath) null else bucket.folderPath)
                            },
                            label = {
                                Text(
                                    text = "${bucket.relativeLabel} (${bucket.fileCount})",
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent.copy(alpha = 0.2f),
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                }
            }
        }

        if (filteredFiles.isEmpty()) {
            item {
                Surface(
                    color = CharcoalSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.SearchOff, contentDescription = null, tint = TextMuted, modifier = Modifier.size(30.dp))
                        Text(
                            text = "Không có tệp phù hợp trong thẻ ${summary.meta.code}",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                        Text(
                            text = "Hãy xóa từ khóa lọc hoặc chọn 'Tất cả' để xem toàn bộ.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else if (summary.meta.type == FileType.IMAGE) {
            // Pure 3-column thumbnail grid: show ONLY thumbnail + 3-dot corner menu.
            // All path details, "Mở tệp", "Mở thư mục", "Sao chép" live inside the 3-dot menu.
            val chunkedImages = filteredFiles.chunked(3)
            items(
                items = chunkedImages,
                key = { row -> row.joinToString("|") { it.file.absolutePath } }
            ) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { item ->
                        ImageThumbnailGridTile(
                            item = item,
                            accent = accent,
                            modifier = Modifier.weight(1f),
                            onOpenFile = { openAnalyzedFile(item) },
                            onOpenFolder = { onOpenFolderInExplorer(item.file.parentFile ?: snapshot.root) },
                            onCopyPath = {
                                val pathText = item.safUri?.toString() ?: item.file.absolutePath
                                clipboardManager.setText(AnnotatedString(pathText))
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Đã sao chép đường dẫn: ${item.file.name}")
                                }
                            },
                            onShowDetails = { detailInfoItem = item }
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            // Compact minimal rows for all other categories:
            // Show only icon thumbnail + concise name/size + 3-dot menu button.
            items(filteredFiles, key = { it.safUri?.toString() ?: it.file.absolutePath }) { item ->
                CompactCategoryFileRow(
                    item = item,
                    meta = summary.meta,
                    onOpenFile = { openAnalyzedFile(item) },
                    onOpenFolder = { onOpenFolderInExplorer(item.file.parentFile ?: snapshot.root) },
                    onCopyPath = {
                        val pathText = item.safUri?.toString() ?: item.file.absolutePath
                        clipboardManager.setText(AnnotatedString(pathText))
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Đã sao chép đường dẫn: ${item.file.name}")
                        }
                    },
                    onShowDetails = { detailInfoItem = item }
                )
            }
        }
    }

    // Detailed path & memory guide modal (triggered from the 3-dot menu)
    detailInfoItem?.let { info ->
        AlertDialog(
            onDismissRequest = { detailInfoItem = null },
            title = {
                Text(
                    text = info.file.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${FileItem.formatBytes(info.size)} • ${FileItem.formatDate(info.lastModified)}",
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                    Surface(
                        color = ObsidianDeep,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Chỉ dẫn vị trí: ${info.memoryGuideBreadcrumbs}",
                                color = GoldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Đường dẫn đầy đủ:\n${info.file.absolutePath}",
                                color = CyanGlow,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                detailInfoItem = null
                                openAnalyzedFile(info)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Mở tệp", color = TextPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                detailInfoItem = null
                                onOpenFolderInExplorer(info.file.parentFile ?: snapshot.root)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Mở thư mục", color = CyanAccent, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(info.file.absolutePath))
                        detailInfoItem = null
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Đã sao chép đường dẫn: ${info.file.name}")
                        }
                    }
                ) {
                    Text("Sao chép đường dẫn", color = CyanGlow, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { detailInfoItem = null }) {
                    Text("Đóng", color = TextMuted)
                }
            },
            containerColor = CharcoalSurfaceVariant
        )
    }
}

@Composable
private fun ImageThumbnailGridTile(
    item: AnalyzedStorageFile,
    accent: Color,
    modifier: Modifier = Modifier,
    onOpenFile: () -> Unit,
    onOpenFolder: () -> Unit,
    onCopyPath: () -> Unit,
    onShowDetails: () -> Unit
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenFile)
            .testTag("analyzer_image_tile_${item.file.name}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.safUri ?: item.file)
                    .crossfade(true)
                    .build(),
                contentDescription = item.file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // 3-dot overflow menu button in top-right corner
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
            ) {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("analyzer_item_more_${item.file.name}")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ObsidianDeep.copy(alpha = 0.78f),
                        border = BorderStroke(0.8.dp, CharcoalSurfaceHighlight),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Tùy chọn ${item.file.name}",
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                AnalyzerItemActionMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    item = item,
                    accent = accent,
                    onOpenFile = onOpenFile,
                    onOpenFolder = onOpenFolder,
                    onCopyPath = onCopyPath,
                    onShowDetails = onShowDetails
                )
            }
        }
    }
}

@Composable
private fun CompactCategoryFileRow(
    item: AnalyzedStorageFile,
    meta: StorageCategoryMeta,
    onOpenFile: () -> Unit,
    onOpenFolder: () -> Unit,
    onCopyPath: () -> Unit,
    onShowDetails: () -> Unit
) {
    val accent = meta.accentColor
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenFile)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        meta.icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.file.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${FileItem.formatBytes(item.size)} • ${FileItem.formatDate(item.lastModified)}",
                    color = accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("analyzer_item_more_${item.file.name}")
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Tùy chọn ${item.file.name}",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                AnalyzerItemActionMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    item = item,
                    accent = accent,
                    onOpenFile = onOpenFile,
                    onOpenFolder = onOpenFolder,
                    onCopyPath = onCopyPath,
                    onShowDetails = onShowDetails
                )
            }
        }
    }
}

@Composable
private fun AnalyzerItemActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    item: AnalyzedStorageFile,
    accent: Color,
    onOpenFile: () -> Unit,
    onOpenFolder: () -> Unit,
    onCopyPath: () -> Unit,
    onShowDetails: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 240.dp, max = 320.dp)
            .background(CharcoalSurfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.file.name,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${FileItem.formatBytes(item.size)} • ${FileItem.formatDate(item.lastModified)}",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Chỉ dẫn: ${item.memoryGuideBreadcrumbs}",
                color = GoldAccent,
                fontSize = 10.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Đường dẫn: ${item.file.absolutePath}",
                color = CyanGlow,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(color = CharcoalSurfaceHighlight)
        DropdownMenuItem(
            text = { Text("Mở tệp", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = accent) },
            onClick = {
                onDismiss()
                onOpenFile()
            }
        )
        DropdownMenuItem(
            text = { Text("Mở thư mục", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null, tint = CyanAccent) },
            onClick = {
                onDismiss()
                onOpenFolder()
            }
        )
        DropdownMenuItem(
            text = { Text("Sao chép đường dẫn", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = GoldAccent) },
            onClick = {
                onDismiss()
                onCopyPath()
            }
        )
        DropdownMenuItem(
            text = { Text("Chi tiết đường dẫn", color = TextSecondary) },
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = TextSecondary) },
            onClick = {
                onDismiss()
                onShowDetails()
            }
        )
    }
}
