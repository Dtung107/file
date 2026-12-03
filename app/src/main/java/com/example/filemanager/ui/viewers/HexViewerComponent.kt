package com.example.filemanager.ui.viewers

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoubleArrow
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.filemanager.binary.HexEditor
import com.example.filemanager.model.FileItem
import com.example.ui.theme.FileManagerThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Data model representing a single 16-byte row in the Hex + ASCII grid.
 */
data class HexGridRow(
    val offset: Long,
    val offsetHex: String,
    val bytes: List<Byte>,
    val hexTokens: List<String>,
    val asciiChars: List<Char>,
    val modifiedColumns: Set<Int> = emptySet()
)

/**
 * Selected byte inspector model for hex/decimal/binary/ASCII inspection and editing.
 */
data class SelectedByteInfo(
    val globalOffset: Long,
    val byteValue: Byte,
    val isModified: Boolean = false
) {
    val unsignedInt: Int get() = byteValue.toInt() and 0xFF
    val hexString: String get() = "%02X".format(unsignedInt)
    val binaryString: String get() = String.format("%8s", Integer.toBinaryString(unsignedInt)).replace(' ', '0')
    val octalString: String get() = Integer.toOctalString(unsignedInt)
    val asciiChar: String get() = if (unsignedInt in 32..126) "'${unsignedInt.toChar()}'" else "Không in được (·)"
}

private data class ByteEditHistoryEntry(
    val offset: Long,
    val previousPendingByte: Byte?
)

/**
 * Pure utility function to parse a byte slice into aligned hexadecimal grid rows + ASCII column.
 * Staged [pendingEdits] (keyed by global file offset) override raw bytes so edits render immediately
 * in both the hex grid and the ASCII column.
 */
fun parseByteArrayToHexGridRows(
    byteArray: ByteArray,
    baseOffset: Long = 0L,
    bytesPerRow: Int = 16,
    pendingEdits: Map<Long, Byte> = emptyMap()
): List<HexGridRow> {
    if (byteArray.isEmpty()) return emptyList()

    val total = byteArray.size
    val rows = ArrayList<HexGridRow>((total + bytesPerRow - 1) / bytesPerRow)
    var i = 0

    while (i < total) {
        val rowOffset = baseOffset + i
        val rowLen = minOf(bytesPerRow, total - i)
        val rowBytes = ArrayList<Byte>(rowLen)
        val hexTokens = ArrayList<String>(bytesPerRow)
        val asciiChars = ArrayList<Char>(bytesPerRow)
        val modifiedCols = HashSet<Int>()

        for (bIdx in 0 until bytesPerRow) {
            if (bIdx < rowLen) {
                val globalOffset = rowOffset + bIdx
                val rawByte = byteArray[i + bIdx]
                val effectiveByte = pendingEdits[globalOffset] ?: rawByte
                if (pendingEdits.containsKey(globalOffset)) {
                    modifiedCols.add(bIdx)
                }
                rowBytes.add(effectiveByte)
                val u = effectiveByte.toInt() and 0xFF
                hexTokens.add("%02X".format(u))
                asciiChars.add(HexEditor.formatAsciiChar(effectiveByte))
            } else {
                hexTokens.add("  ")
                asciiChars.add(' ')
            }
        }

        rows.add(
            HexGridRow(
                offset = rowOffset,
                offsetHex = "%08X".format(rowOffset),
                bytes = rowBytes,
                hexTokens = hexTokens,
                asciiChars = asciiChars,
                modifiedColumns = modifiedCols
            )
        )
        i += bytesPerRow
    }
    return rows
}

/**
 * Interactive Hex Editor component that reads a file in paged chunks on Dispatchers.IO and displays
 * its contents as a 16-column hexadecimal grid alongside a synchronized ASCII column.
 * Supports inspecting offsets, searching hex/ASCII patterns, jumping to offsets, and editing/saving bytes.
 */
@Composable
fun HexEditorComponent(
    file: File,
    modifier: Modifier = Modifier,
    pageSizeBytes: Int = 1024, // 1KB per page (64 rows x 16 bytes)
    readOnly: Boolean = false,
    onClose: (() -> Unit)? = null,
    onOpenTextViewer: ((File) -> Unit)? = null
) {
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val colorScheme = MaterialTheme.colorScheme
    val techColors = FileManagerThemeTokens.colors

    var currentBytes by remember { mutableStateOf<ByteArray?>(null) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(1) }
    var totalFileSize by remember { mutableLongStateOf(0L) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Pending byte edits keyed by global file offset so edits persist across page switches until saved
    val pendingEdits = remember(file) { mutableStateMapOf<Long, Byte>() }
    val undoStack = remember(file) { mutableListOf<ByteEditHistoryEntry>() }

    var selectedOffset by remember { mutableStateOf<Long?>(null) }
    var hexEditInput by remember { mutableStateOf("") }
    var asciiEditInput by remember { mutableStateOf("") }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var showHeaderInfoDialog by remember { mutableStateOf(false) }
    var headerAnalysisText by remember { mutableStateOf("") }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isHexSearch by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchMatches by remember { mutableStateOf<List<Long>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }

    val lazyListState = rememberLazyListState()

    val pageStartOffset = currentPageIndex.toLong() * pageSizeBytes
    val currentRows = remember(currentBytes, pageStartOffset, pendingEdits.toMap()) {
        currentBytes?.let { bytes ->
            parseByteArrayToHexGridRows(
                byteArray = bytes,
                baseOffset = pageStartOffset,
                bytesPerRow = 16,
                pendingEdits = pendingEdits
            )
        } ?: emptyList()
    }

    fun getEffectiveByteAt(globalOffset: Long): Byte? {
        pendingEdits[globalOffset]?.let { return it }
        val bytes = currentBytes ?: return null
        val localIdx = (globalOffset - pageStartOffset).toInt()
        return if (localIdx in bytes.indices) bytes[localIdx] else null
    }

    fun selectByte(globalOffset: Long) {
        val byteVal = getEffectiveByteAt(globalOffset) ?: return
        selectedOffset = globalOffset
        val u = byteVal.toInt() and 0xFF
        hexEditInput = "%02X".format(u)
        asciiEditInput = if (u in 32..126) u.toChar().toString() else ""
    }

    val selectedByteInfo: SelectedByteInfo? = selectedOffset?.let { off ->
        getEffectiveByteAt(off)?.let { valByte ->
            SelectedByteInfo(
                globalOffset = off,
                byteValue = valByte,
                isModified = pendingEdits.containsKey(off)
            )
        }
    }

    fun loadPage(page: Int, selectOffsetAfterLoad: Long? = null) {
        isLoading = true
        errorMessage = null

        coroutineScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    if (!file.exists() || !file.canRead()) {
                        throw IllegalArgumentException("Không thể mở tệp để đọc dữ liệu nhị phân")
                    }
                    val size = file.length()
                    if (size == 0L) {
                        return@withContext LoadedHexSlice(ByteArray(0), 0L, 1, 0)
                    }
                    val pages = (((size - 1) / pageSizeBytes) + 1).toInt()
                    val targetPage = page.coerceIn(0, (pages - 1).coerceAtLeast(0))
                    val startOffset = targetPage.toLong() * pageSizeBytes
                    val toRead = minOf(pageSizeBytes.toLong(), size - startOffset).toInt()

                    val buffer = ByteArray(toRead)
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(startOffset)
                        raf.readFully(buffer)
                    }
                    LoadedHexSlice(buffer, size, pages, targetPage)
                }

                currentBytes = loaded.bytes
                totalFileSize = loaded.totalSize
                totalPages = loaded.totalPages
                currentPageIndex = loaded.pageIndex

                if (selectOffsetAfterLoad != null && selectOffsetAfterLoad in 0 until loaded.totalSize) {
                    val targetStart = loaded.pageIndex.toLong() * pageSizeBytes
                    val localIdx = (selectOffsetAfterLoad - targetStart).toInt()
                    if (localIdx in loaded.bytes.indices) {
                        val effective = pendingEdits[selectOffsetAfterLoad] ?: loaded.bytes[localIdx]
                        selectedOffset = selectOffsetAfterLoad
                        val u = effective.toInt() and 0xFF
                        hexEditInput = "%02X".format(u)
                        asciiEditInput = if (u in 32..126) u.toChar().toString() else ""
                        val targetRowIdx = (localIdx / 16).coerceAtLeast(0)
                        lazyListState.scrollToItem(targetRowIdx)
                    }
                } else {
                    selectedOffset = null
                    hexEditInput = ""
                    asciiEditInput = ""
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Lỗi khi đọc dữ liệu tệp nhị phân"
            } finally {
                isLoading = false
            }
        }
    }

    fun stageByteEdit(globalOffset: Long, newByte: Byte) {
        if (readOnly) return
        val currentRaw = currentBytes?.let { bytes ->
            val local = (globalOffset - pageStartOffset).toInt()
            if (local in bytes.indices) bytes[local] else null
        }
        val prevPending = pendingEdits[globalOffset]
        if ((prevPending ?: currentRaw) == newByte) return

        undoStack.add(ByteEditHistoryEntry(globalOffset, prevPending))
        if (currentRaw != null && newByte == currentRaw) {
            pendingEdits.remove(globalOffset)
        } else {
            pendingEdits[globalOffset] = newByte
        }
        val u = newByte.toInt() and 0xFF
        hexEditInput = "%02X".format(u)
        asciiEditInput = if (u in 32..126) u.toChar().toString() else ""
    }

    fun undoLastEdit() {
        val last = undoStack.removeLastOrNull() ?: return
        if (last.previousPendingByte == null) {
            pendingEdits.remove(last.offset)
        } else {
            pendingEdits[last.offset] = last.previousPendingByte
        }
        val targetPage = (last.offset / pageSizeBytes).toInt()
        if (targetPage != currentPageIndex) {
            loadPage(targetPage, selectOffsetAfterLoad = last.offset)
        } else {
            selectByte(last.offset)
        }
    }

    fun saveEditsToFile(closeAfterSave: Boolean = false) {
        if (readOnly || pendingEdits.isEmpty() || isSaving) return
        isSaving = true
        val editsSnapshot = pendingEdits.toMap()
        coroutineScope.launch {
            val result = HexEditor.saveModifiedBytes(file, editsSnapshot)
            isSaving = false
            if (result.isSuccess) {
                val count = result.getOrDefault(editsSnapshot.size)
                pendingEdits.clear()
                undoStack.clear()
                if (closeAfterSave && onClose != null) {
                    onClose()
                } else {
                    loadPage(currentPageIndex, selectOffsetAfterLoad = selectedOffset)
                    snackbarHostState.showSnackbar("Đã lưu $count byte thay đổi vào tệp")
                }
            } else {
                snackbarHostState.showSnackbar(
                    result.exceptionOrNull()?.message ?: "Không thể lưu thay đổi vào tệp"
                )
            }
        }
    }

    fun handleBackRequest() {
        if (!readOnly && pendingEdits.isNotEmpty()) {
            showUnsavedExitDialog = true
        } else {
            onClose?.invoke()
        }
    }

    if (onClose != null && !readOnly && pendingEdits.isNotEmpty()) {
        BackHandler(enabled = true) {
            handleBackRequest()
        }
    }

    LaunchedEffect(file) {
        loadPage(0)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top Toolbar
            Surface(
                color = colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (onClose != null) {
                                IconButton(
                                    onClick = { handleBackRequest() },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("hex_back_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Quay lại",
                                        tint = colorScheme.onSurface
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = file.name,
                                        color = colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (readOnly) {
                                            colorScheme.primary.copy(alpha = 0.16f)
                                        } else {
                                            techColors.cyanGlow.copy(alpha = 0.14f)
                                        },
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (readOnly) colorScheme.primary.copy(alpha = 0.45f)
                                            else techColors.cyanGlow.copy(alpha = 0.5f)
                                        )
                                    ) {
                                        Text(
                                            text = if (readOnly) "READ-ONLY" else "HEX EDITOR",
                                            color = if (readOnly) colorScheme.primary else techColors.cyanGlow,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    if (pendingEdits.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = techColors.warning.copy(alpha = 0.18f),
                                            border = BorderStroke(0.8.dp, techColors.warning.copy(alpha = 0.6f))
                                        ) {
                                            Text(
                                                text = "*${pendingEdits.size}",
                                                color = techColors.warning,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${FileItem.formatBytes(totalFileSize)} • Khối ${currentPageIndex + 1}/$totalPages",
                                    color = techColors.mutedText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!readOnly && pendingEdits.isNotEmpty()) {
                                IconButton(
                                    onClick = { undoLastEdit() },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("hex_undo_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = "Hoàn tác byte vừa sửa",
                                        tint = techColors.warning,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { saveEditsToFile(closeAfterSave = false) },
                                    enabled = !isSaving,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("hex_save_button")
                                ) {
                                    Icon(
                                        Icons.Default.Save,
                                        contentDescription = "Lưu thay đổi",
                                        tint = techColors.success,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    searchError = null
                                    showSearchDialog = true
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("hex_search_button")
                            ) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = "Tìm kiếm Hex hoặc ASCII",
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = { showJumpDialog = true },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("hex_jump_button")
                            ) {
                                Icon(
                                    Icons.Default.DoubleArrow,
                                    contentDescription = "Chuyển đến Offset",
                                    tint = techColors.cyanGlow,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { showMoreMenu = true },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("hex_more_button")
                                ) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = "Tùy chọn khác",
                                        tint = colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    modifier = Modifier.background(colorScheme.surfaceVariant)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Phân tích Header tệp", color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Info, null, tint = techColors.cyanGlow) },
                                        onClick = {
                                            showMoreMenu = false
                                            headerAnalysisText = HexEditor.getHeaderAnalysis(file)
                                            showHeaderInfoDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Sao chép khối HEX hiện tại", color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = colorScheme.primary) },
                                        onClick = {
                                            showMoreMenu = false
                                            val hexDump = currentRows.joinToString("\n") { row ->
                                                "${row.offsetHex}  ${row.hexTokens.joinToString(" ")}  |${row.asciiChars.joinToString("")}|"
                                            }
                                            clipboardManager.setText(AnnotatedString(hexDump))
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar("Đã sao chép bảng HEX khối hiện tại")
                                            }
                                        }
                                    )
                                    if (!readOnly && pendingEdits.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Hủy ${pendingEdits.size} thay đổi chưa lưu", color = colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = colorScheme.error) },
                                            onClick = {
                                                showMoreMenu = false
                                                pendingEdits.clear()
                                                undoStack.clear()
                                                selectedOffset?.let { selectByte(it) }
                                            }
                                        )
                                    }
                                    if (onOpenTextViewer != null) {
                                        DropdownMenuItem(
                                            text = { Text("Mở bằng trình xem văn bản", color = techColors.success) },
                                            leadingIcon = { Icon(Icons.Default.Article, null, tint = techColors.success) },
                                            onClick = {
                                                showMoreMenu = false
                                                onOpenTextViewer(file)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colorScheme.outline, thickness = 0.8.dp)
                }
            }

            // Main Hex Grid + ASCII Column Area
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colorScheme.primary)
                }
            } else if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }
            } else if (currentRows.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Tệp không có dữ liệu (0 bytes)", color = techColors.mutedText)
                }
            } else {
                val hScrollState = rememberScrollState()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // Sticky Synchronized Column Headers (OFFSET | 00..07  08..0F | ASCII)
                    Surface(
                        color = colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(hScrollState)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OFFSET",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = techColors.cyanGlow,
                                modifier = Modifier.width(74.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))

                            Row(modifier = Modifier.width(366.dp)) {
                                for (col in 0 until 16) {
                                    Text(
                                        text = "%02X".format(col),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (col < 8) colorScheme.primary else colorScheme.secondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width(22.dp)
                                    )
                                    if (col == 7) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                    } else if (col < 15) {
                                        Spacer(modifier = Modifier.width(1.dp))
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))

                            Text(
                                text = "ASCII",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = techColors.goldAccent,
                                modifier = Modifier.width(142.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = colorScheme.outlineVariant, thickness = 0.8.dp)

                    // Virtualized Hex + ASCII Rows
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("hex_grid_container")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(hScrollState)
                        ) {
                            LazyColumn(
                                state = lazyListState,
                                modifier = Modifier.fillMaxHeight(),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                itemsIndexed(
                                    items = currentRows,
                                    key = { _, row -> row.offset }
                                ) { _, row ->
                                    HexRowItem(
                                        row = row,
                                        selectedByteOffset = selectedOffset,
                                        onByteSelected = { globalOffset ->
                                            selectByte(globalOffset)
                                        }
                                    )
                                    HorizontalDivider(
                                        color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        thickness = 0.5.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Selected Byte Inspector & Inline Editor Bar
            AnimatedVisibility(visible = selectedByteInfo != null) {
                selectedByteInfo?.let { sel ->
                    Surface(
                        color = colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (sel.isModified) techColors.warning.copy(alpha = 0.7f)
                            else colorScheme.primary.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hex_byte_inspector")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Row 1: Offset + Stepper (< / >) + Copy/Close
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "0x%08X (%d)".format(sel.globalOffset, sel.globalOffset),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = if (sel.isModified) techColors.warning else techColors.cyanGlow,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (sel.isModified) {
                                        Text(
                                            text = "[đã sửa]",
                                            fontSize = 10.sp,
                                            color = techColors.warning,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Step Prev Byte
                                    IconButton(
                                        onClick = {
                                            val prev = sel.globalOffset - 1
                                            if (prev >= pageStartOffset) {
                                                selectByte(prev)
                                            }
                                        },
                                        enabled = sel.globalOffset > pageStartOffset,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.ChevronLeft,
                                            contentDescription = "Byte trước",
                                            tint = colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    // Step Next Byte
                                    val pageEndExclusive = pageStartOffset + (currentBytes?.size ?: 0)
                                    IconButton(
                                        onClick = {
                                            val next = sel.globalOffset + 1
                                            if (next < pageEndExclusive) {
                                                selectByte(next)
                                            }
                                        },
                                        enabled = sel.globalOffset + 1 < pageEndExclusive,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.ChevronRight,
                                            contentDescription = "Byte kế",
                                            tint = colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString("0x${sel.hexString}"))
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("Chép", fontSize = 11.sp, color = colorScheme.primary)
                                    }
                                    TextButton(
                                        onClick = { selectedOffset = null },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("Đóng", fontSize = 11.sp, color = techColors.mutedText)
                                    }
                                }
                            }

                            // Row 2: Value readouts (Hex / Dec / Bin / ASCII)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Hex:${sel.hexString}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = "Dec:${sel.unsignedInt}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = "Bin:${sel.binaryString}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Char:${sel.asciiChar}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = techColors.success,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Row 3 (Edit mode only): Synchronized Hex + ASCII Quick Editor
                            if (!readOnly) {
                                val parsedInputByte = HexEditor.parseHexByte(hexEditInput)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // Hex 2-digit input
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("HEX", fontSize = 10.sp, color = techColors.cyanGlow, fontWeight = FontWeight.Bold)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = colorScheme.background,
                                            border = BorderStroke(
                                                1.dp,
                                                if (parsedInputByte != null) colorScheme.primary else colorScheme.error
                                            ),
                                            modifier = Modifier
                                                .width(54.dp)
                                                .height(34.dp)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 6.dp)
                                            ) {
                                                BasicTextField(
                                                    value = hexEditInput,
                                                    onValueChange = { raw ->
                                                        val filtered = raw.uppercase()
                                                            .filter { it in '0'..'9' || it in 'A'..'F' }
                                                            .take(2)
                                                        hexEditInput = filtered
                                                        HexEditor.parseHexByte(filtered)?.let { b ->
                                                            val u = b.toInt() and 0xFF
                                                            asciiEditInput = if (u in 32..126) u.toChar().toString() else ""
                                                        }
                                                    },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                                    textStyle = TextStyle(
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colorScheme.onSurface,
                                                        textAlign = TextAlign.Center
                                                    ),
                                                    cursorBrush = SolidColor(colorScheme.primary),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("hex_byte_hex_input")
                                                )
                                            }
                                        }
                                    }

                                    // ASCII 1-char input
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("ASCII", fontSize = 10.sp, color = techColors.goldAccent, fontWeight = FontWeight.Bold)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = colorScheme.background,
                                            border = BorderStroke(1.dp, colorScheme.outline),
                                            modifier = Modifier
                                                .width(42.dp)
                                                .height(34.dp)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 6.dp)
                                            ) {
                                                BasicTextField(
                                                    value = asciiEditInput,
                                                    onValueChange = { raw ->
                                                        val ch = raw.lastOrNull()?.takeIf { it.code in 32..126 }
                                                        if (ch != null) {
                                                            asciiEditInput = ch.toString()
                                                            hexEditInput = "%02X".format(ch.code)
                                                        } else if (raw.isEmpty()) {
                                                            asciiEditInput = ""
                                                        }
                                                    },
                                                    singleLine = true,
                                                    textStyle = TextStyle(
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = techColors.success,
                                                        textAlign = TextAlign.Center
                                                    ),
                                                    cursorBrush = SolidColor(techColors.success),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("hex_byte_ascii_input")
                                                )
                                            }
                                        }
                                    }

                                    // Quick Zero ("00") chip
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = colorScheme.surfaceVariant,
                                        border = BorderStroke(0.8.dp, colorScheme.outline),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                stageByteEdit(sel.globalOffset, 0x00.toByte())
                                            }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Text(
                                                "00",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.weight(1f))

                                    // Apply byte change button
                                    Button(
                                        onClick = {
                                            parsedInputByte?.let { newByte ->
                                                stageByteEdit(sel.globalOffset, newByte)
                                            }
                                        },
                                        enabled = parsedInputByte != null && parsedInputByte != sel.byteValue,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("hex_apply_byte_button")
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Áp dụng", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Pagination Footer Bar
            Surface(
                color = colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Column {
                    HorizontalDivider(color = colorScheme.outline, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { if (currentPageIndex > 0) loadPage(currentPageIndex - 1) },
                            enabled = currentPageIndex > 0,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("hex_prev_page_button")
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Khối trước", fontSize = 11.5.sp)
                        }

                        Text(
                            text = "Khối ${currentPageIndex + 1} / $totalPages",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            fontSize = 11.5.sp
                        )

                        FilledTonalButton(
                            onClick = { if (currentPageIndex + 1 < totalPages) loadPage(currentPageIndex + 1) },
                            enabled = currentPageIndex + 1 < totalPages,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("hex_next_page_button")
                        ) {
                            Text("Khối sau", fontSize = 11.5.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    // Dialog: Jump to offset
    if (showJumpDialog) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Chuyển đến Offset", color = colorScheme.onSurface) },
            text = {
                Column {
                    Text(
                        text = "Nhập địa chỉ Offset thập lục phân (vd: 1A0, 0x200) hoặc thập phân (vd: 512):",
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = { jumpInput = it },
                        placeholder = { Text("Ví dụ: 0x100 hoặc 256", color = techColors.mutedText) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorScheme.primary,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJumpDialog = false
                        val cleaned = jumpInput.trim()
                        val targetOffset = try {
                            if (cleaned.startsWith("0x", ignoreCase = true)) {
                                cleaned.substring(2).toLong(16)
                            } else if (cleaned.isNotEmpty() && cleaned.all { it.isDigit() }) {
                                cleaned.toLong()
                            } else {
                                cleaned.toLong(16)
                            }
                        } catch (_: Exception) {
                            null
                        }
                        if (targetOffset != null && targetOffset >= 0 && targetOffset < totalFileSize) {
                            val targetPage = (targetOffset / pageSizeBytes).toInt()
                            loadPage(targetPage, selectOffsetAfterLoad = targetOffset)
                        } else {
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("Offset không hợp lệ hoặc vượt quá dung lượng tệp")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary)
                ) {
                    Text("Đi tới")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("Hủy", color = techColors.mutedText)
                }
            },
            containerColor = colorScheme.surface
        )
    }

    // Dialog: Header Analysis
    if (showHeaderInfoDialog) {
        AlertDialog(
            onDismissRequest = { showHeaderInfoDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = techColors.cyanGlow)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Phân tích Header tệp", color = colorScheme.onSurface)
                }
            },
            text = {
                Surface(
                    color = colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = headerAnalysisText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showHeaderInfoDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary)
                ) {
                    Text("Đóng")
                }
            },
            containerColor = colorScheme.surface
        )
    }

    // Dialog: Search Hex / Text
    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Tìm kiếm trong tệp nhị phân", color = colorScheme.onSurface) },
            text = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !isHexSearch,
                            onClick = { isHexSearch = false },
                            label = { Text("Văn bản ASCII") }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FilterChip(
                            selected = isHexSearch,
                            onClick = { isHexSearch = true },
                            label = { Text("Chuỗi HEX") }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            searchError = null
                        },
                        placeholder = {
                            Text(
                                if (isHexSearch) "Ví dụ: 4D 5A hoặc 504B" else "Ví dụ: PNG, PK, header...",
                                color = techColors.mutedText
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorScheme.primary,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (searchError != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(searchError ?: "", color = colorScheme.error, fontSize = 12.sp)
                    }

                    if (isSearching) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(color = colorScheme.primary, modifier = Modifier.fillMaxWidth())
                    } else if (searchMatches.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Tìm thấy ${searchMatches.size} kết quả:", color = techColors.success, fontSize = 12.sp)
                        LazyColumn(modifier = Modifier.heightIn(max = 130.dp)) {
                            itemsIndexed(searchMatches) { _, matchOffset ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showSearchDialog = false
                                            val targetPage = (matchOffset / pageSizeBytes).toInt()
                                            loadPage(targetPage, selectOffsetAfterLoad = matchOffset)
                                        }
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "0x%08X".format(matchOffset),
                                        fontFamily = FontFamily.Monospace,
                                        color = techColors.cyanGlow,
                                        fontSize = 12.sp
                                    )
                                    Text("Offset $matchOffset", color = techColors.mutedText, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (searchQuery.isNotBlank()) {
                            isSearching = true
                            searchError = null
                            coroutineScope.launch {
                                val res = HexEditor.searchPattern(file, searchQuery, isHexSearch)
                                if (res.isSuccess) {
                                    searchMatches = res.getOrDefault(emptyList())
                                    if (searchMatches.isEmpty()) {
                                        searchError = "Không tìm thấy kết quả phù hợp"
                                    }
                                } else {
                                    searchError = res.exceptionOrNull()?.message ?: "Lỗi tìm kiếm"
                                }
                                isSearching = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary),
                    enabled = !isSearching && searchQuery.isNotBlank()
                ) {
                    Text("Tìm kiếm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSearchDialog = false }) {
                    Text("Đóng", color = techColors.mutedText)
                }
            },
            containerColor = colorScheme.surface
        )
    }

    // Dialog: Unsaved changes confirmation on exit
    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("Lưu thay đổi?", color = colorScheme.onSurface) },
            text = {
                Text(
                    "Bạn có ${pendingEdits.size} byte đã chỉnh sửa nhưng chưa lưu vào tệp ${file.name}. Bạn muốn lưu trước khi thoát không?",
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedExitDialog = false
                        saveEditsToFile(closeAfterSave = true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary)
                ) {
                    Text("Lưu & Thoát")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showUnsavedExitDialog = false
                            pendingEdits.clear()
                            undoStack.clear()
                            onClose?.invoke()
                        }
                    ) {
                        Text("Bỏ thay đổi", color = colorScheme.error)
                    }
                    TextButton(onClick = { showUnsavedExitDialog = false }) {
                        Text("Ở lại", color = techColors.mutedText)
                    }
                }
            },
            containerColor = colorScheme.surface
        )
    }
}

/**
 * Backwards-compatible read-only alias around [HexEditorComponent].
 */
@Composable
fun ReadOnlyHexViewer(
    file: File,
    modifier: Modifier = Modifier,
    pageSizeBytes: Int = 1024,
    onClose: (() -> Unit)? = null,
    onOpenTextViewer: ((File) -> Unit)? = null
) {
    HexEditorComponent(
        file = file,
        modifier = modifier,
        pageSizeBytes = pageSizeBytes,
        readOnly = true,
        onClose = onClose,
        onOpenTextViewer = onOpenTextViewer
    )
}

/**
 * Individual 16-byte row rendering Offset, 16 interactive Hex Byte Cells, and 16 interactive ASCII Characters.
 */
@Composable
private fun HexRowItem(
    row: HexGridRow,
    selectedByteOffset: Long?,
    onByteSelected: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val techColors = FileManagerThemeTokens.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Offset Gutter
        Text(
            text = row.offsetHex,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = techColors.cyanGlow,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(74.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))

        // 16 Hex Byte Cells (00..07 and 08..0F)
        Row(
            modifier = Modifier.width(366.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (col in 0 until 16) {
                val hexStr = row.hexTokens[col]
                val byteOffset = row.offset + col
                val hasByte = col < row.bytes.size
                val isSelected = selectedByteOffset == byteOffset && hasByte
                val isModified = col in row.modifiedColumns && hasByte

                val bgColor = when {
                    isSelected -> colorScheme.primary
                    isModified -> techColors.warning.copy(alpha = 0.22f)
                    else -> Color.Transparent
                }
                val textColor = when {
                    isSelected -> colorScheme.onPrimary
                    isModified -> techColors.goldAccent
                    hasByte -> {
                        val bVal = row.bytes[col].toInt() and 0xFF
                        if (bVal == 0) techColors.mutedText else colorScheme.onSurface
                    }
                    else -> Color.Transparent
                }

                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(22.dp)
                        .background(bgColor, shape = RoundedCornerShape(3.dp))
                        .then(
                            if (isModified && !isSelected) {
                                Modifier.border(
                                    0.7.dp,
                                    techColors.warning.copy(alpha = 0.65f),
                                    RoundedCornerShape(3.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable(enabled = hasByte) {
                            if (hasByte) onByteSelected(byteOffset)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = hexStr,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = textColor,
                        fontWeight = if (isSelected || isModified) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }

                if (col == 7) {
                    Spacer(modifier = Modifier.width(8.dp))
                } else if (col < 15) {
                    Spacer(modifier = Modifier.width(1.dp))
                }
            }
        }
        Spacer(modifier = Modifier.width(10.dp))

        // Interactive Synchronized ASCII Column (16 characters)
        Row(
            modifier = Modifier
                .width(142.dp)
                .background(colorScheme.surfaceVariant.copy(alpha = 0.65f), shape = RoundedCornerShape(4.dp))
                .border(0.6.dp, colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (col in 0 until 16) {
                val ch = row.asciiChars[col]
                val byteOffset = row.offset + col
                val hasByte = col < row.bytes.size
                val isSelected = selectedByteOffset == byteOffset && hasByte
                val isModified = col in row.modifiedColumns && hasByte

                val charBg = when {
                    isSelected -> colorScheme.primary.copy(alpha = 0.85f)
                    isModified -> techColors.warning.copy(alpha = 0.22f)
                    else -> Color.Transparent
                }
                val charColor = when {
                    isSelected -> colorScheme.onPrimary
                    isModified -> techColors.goldAccent
                    ch == '·' -> techColors.mutedText
                    else -> techColors.success
                }

                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height(18.dp)
                        .background(charBg, shape = RoundedCornerShape(2.dp))
                        .clickable(enabled = hasByte) {
                            if (hasByte) onByteSelected(byteOffset)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ch.toString(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = charColor,
                        fontWeight = if (isSelected || isModified) FontWeight.ExtraBold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

private data class LoadedHexSlice(
    val bytes: ByteArray,
    val totalSize: Long,
    val totalPages: Int,
    val pageIndex: Int
)
