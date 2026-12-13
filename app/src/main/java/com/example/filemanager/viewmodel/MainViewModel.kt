package com.example.filemanager.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.filemanager.archive.ArchiveCompressionConfig
import com.example.filemanager.archive.ArchiveManager
import com.example.filemanager.archive.ArchivePasswordRequiredException
import com.example.filemanager.model.*
import com.example.filemanager.ui.analyzer.ActiveToolView
import com.example.filemanager.ui.analyzer.StorageScanSnapshot
import com.example.filemanager.utils.CrossWindowTransferBus
import com.example.filemanager.utils.CrossWindowTransferEvent
import com.example.filemanager.utils.FileOperations
import com.example.filemanager.utils.FileUtils
import com.example.filemanager.utils.SafManager
import com.example.filemanager.utils.StoragePermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

sealed class ScreenDestination {
    data object Home : ScreenDestination()
    data object Files : ScreenDestination()
    data object GameData : ScreenDestination()
    data object Analyzer : ScreenDestination()
    data object Settings : ScreenDestination()
    data class TextViewer(val file: File) : ScreenDestination()
    data class ApkInspector(val file: File) : ScreenDestination()
    data class SqliteViewer(val file: File) : ScreenDestination()
    data class HexViewer(val file: File) : ScreenDestination()
    data class ArchiveViewer(val file: File) : ScreenDestination()
    data class MediaViewer(val file: File, val type: FileType) : ScreenDestination()
}

enum class DualPaneSplit {
    VERTICAL,   // Top / Bottom
    HORIZONTAL  // Left / Right
}

enum class AppOrientationMode(val label: String) {
    AUTO("Tự động"),
    PORTRAIT("Chân dung"),
    LANDSCAPE("Xoay ngang")
}

data class SafLocation(
    val treeUri: Uri,
    val currentDocUri: Uri,
    val displayName: String,
    val breadcrumbs: List<Pair<String, Uri>>
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("file_manager_pro_prefs", Context.MODE_PRIVATE)

    private val _startInFilesByDefault = MutableStateFlow(prefs.getBoolean("start_in_files_by_default", false))
    val startInFilesByDefault: StateFlow<Boolean> = _startInFilesByDefault.asStateFlow()

    private val _defaultStartupFolderPath = MutableStateFlow<String?>(prefs.getString("default_startup_folder_path", null))
    val defaultStartupFolderPath: StateFlow<String?> = _defaultStartupFolderPath.asStateFlow()

    private fun safeExternalStorageRoot(): File {
        return runCatching { Environment.getExternalStorageDirectory() }
            .getOrNull()
            ?: getApplication<Application>().filesDir
    }

    private fun safeDownloadsDir(): File {
        val downloads = runCatching {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        return downloads?.takeIf { it.exists() && it.canRead() } ?: safeExternalStorageRoot()
    }

    private fun resolveInitialStartupDirectory(): File {
        val defaultRoot = safeExternalStorageRoot()
        if (!prefs.getBoolean("start_in_files_by_default", false)) return defaultRoot
        val savedPath = prefs.getString("default_startup_folder_path", null)
        return savedPath?.let { File(it) }?.takeIf { it.exists() && it.isDirectory && it.canRead() } ?: defaultRoot
    }

    private val _currentScreen = MutableStateFlow<ScreenDestination>(
        if (prefs.getBoolean("start_in_files_by_default", false)) ScreenDestination.Files else ScreenDestination.Home
    )
    val currentScreen: StateFlow<ScreenDestination> = _currentScreen.asStateFlow()

    private val _navigationHistory = mutableListOf<ScreenDestination>()
    private var primaryLoadJob: Job? = null
    private var secondaryLoadJob: Job? = null

    // Analyzer navigation & cached scan state (preserved across viewer/explorer roundtrips)
    private val _analyzerSubView = MutableStateFlow<ActiveToolView>(ActiveToolView.None)
    val analyzerSubView: StateFlow<ActiveToolView> = _analyzerSubView.asStateFlow()

    private val _analyzerSelectedCategory = MutableStateFlow<FileType?>(null)
    val analyzerSelectedCategory: StateFlow<FileType?> = _analyzerSelectedCategory.asStateFlow()

    private val _analyzerSelectedFolderPath = MutableStateFlow<String?>(null)
    val analyzerSelectedFolderPath: StateFlow<String?> = _analyzerSelectedFolderPath.asStateFlow()

    private val _analyzerStorageSnapshot = MutableStateFlow<StorageScanSnapshot?>(null)
    val analyzerStorageSnapshot: StateFlow<StorageScanSnapshot?> = _analyzerStorageSnapshot.asStateFlow()

    // Primary Pane Directory & Backstack (Local + SAF)
    private val _currentDirectory = MutableStateFlow<File>(resolveInitialStartupDirectory())
    val currentDirectory: StateFlow<File> = _currentDirectory.asStateFlow()

    private val _directoryBackStack = mutableListOf<File>()

    private val _persistedSafFolders = MutableStateFlow<List<SafManager.SafFolderEntry>>(emptyList())
    val persistedSafFolders: StateFlow<List<SafManager.SafFolderEntry>> = _persistedSafFolders.asStateFlow()

    private val _currentSafLocation = MutableStateFlow<SafLocation?>(null)
    val currentSafLocation: StateFlow<SafLocation?> = _currentSafLocation.asStateFlow()

    private val _safBackStack = mutableListOf<Uri>()

    private val _activeCategoryTitle = MutableStateFlow<String?>(null)
    val activeCategoryTitle: StateFlow<String?> = _activeCategoryTitle.asStateFlow()

    private val _fileItems = MutableStateFlow<List<FileItem>>(emptyList())
    val fileItems: StateFlow<List<FileItem>> = _fileItems.asStateFlow()

    private val _isLoading = MutableStateFlow<Boolean>(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // Secondary Pane (Dual Pane / Split Screen)
    private val _isDualPaneMode = MutableStateFlow(false)
    val isDualPaneMode: StateFlow<Boolean> = _isDualPaneMode.asStateFlow()

    private val _dualPaneSplit = MutableStateFlow(DualPaneSplit.VERTICAL)
    val dualPaneSplit: StateFlow<DualPaneSplit> = _dualPaneSplit.asStateFlow()

    private val _secondaryDirectory = MutableStateFlow<File>(safeDownloadsDir())
    val secondaryDirectory: StateFlow<File> = _secondaryDirectory.asStateFlow()

    private val _secondaryFileItems = MutableStateFlow<List<FileItem>>(emptyList())
    val secondaryFileItems: StateFlow<List<FileItem>> = _secondaryFileItems.asStateFlow()

    private val _secondaryBackStack = mutableListOf<File>()

    private val _secondaryLoading = MutableStateFlow(false)
    val secondaryLoading: StateFlow<Boolean> = _secondaryLoading.asStateFlow()

    private val _activePaneIndex = MutableStateFlow(0) // 0: Pane A (Primary), 1: Pane B (Secondary)
    val activePaneIndex: StateFlow<Int> = _activePaneIndex.asStateFlow()

    private val _storageVolumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val storageVolumes: StateFlow<List<StorageVolumeInfo>> = _storageVolumes.asStateFlow()

    private val _clipboard = MutableStateFlow<ClipboardState?>(null)
    val clipboard: StateFlow<ClipboardState?> = _clipboard.asStateFlow()

    private val _selectedItems = MutableStateFlow<Set<FileItem>>(emptySet())
    val selectedItems: StateFlow<Set<FileItem>> = _selectedItems.asStateFlow()

    private val _isMultiSelectMode = MutableStateFlow<Boolean>(false)
    val isMultiSelectMode: StateFlow<Boolean> = _isMultiSelectMode.asStateFlow()

    private val _sortOption = MutableStateFlow(SortOption(SortField.NAME, SortOrder.ASCENDING))
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showHiddenFiles = MutableStateFlow(prefs.getBoolean("show_hidden_files", false))
    val showHiddenFiles: StateFlow<Boolean> = _showHiddenFiles.asStateFlow()

    private val _isGridView = MutableStateFlow(prefs.getBoolean("is_grid_view", false))
    val isGridView: StateFlow<Boolean> = _isGridView.asStateFlow()

    private val _orientationMode = MutableStateFlow(
        runCatching {
            AppOrientationMode.valueOf(prefs.getString("orientation_mode", AppOrientationMode.AUTO.name) ?: AppOrientationMode.AUTO.name)
        }.getOrDefault(AppOrientationMode.AUTO)
    )
    val orientationMode: StateFlow<AppOrientationMode> = _orientationMode.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _recentFilePaths = MutableStateFlow<List<String>>(
        prefs.getString("recent_files", "")?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    )
    val recentFilePaths: StateFlow<List<String>> = _recentFilePaths.asStateFlow()

    private val _operationProgress = MutableStateFlow(OperationProgress())
    val operationProgress: StateFlow<OperationProgress> = _operationProgress.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _hasStoragePermission = MutableStateFlow(StoragePermissionHelper.hasSafAccess(application))
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    init {
        runCatching {
            application.deleteSharedPreferences("file_manager_github_ext_prefs")
        }
        if (_currentScreen.value is ScreenDestination.Files) {
            _navigationHistory.add(ScreenDestination.Home)
        }
        refreshSafFolders()
        refreshStorageVolumes()
        loadDirectory(_currentDirectory.value)
        viewModelScope.launch {
            CrossWindowTransferBus.events.collect { event ->
                val affectedDirs = buildSet {
                    add(event.targetDirectoryPath)
                    event.sourcePaths.forEach { path ->
                        File(path).parentFile?.absolutePath?.let { add(it) }
                    }
                }
                if (event.isMove) {
                    val movedSet = event.sourcePaths.toSet()
                    val remaining = _selectedItems.value.filterNot { movedSet.contains(it.path) }.toSet()
                    _selectedItems.value = remaining
                    _isMultiSelectMode.value = remaining.isNotEmpty()
                }
                if (affectedDirs.contains(_currentDirectory.value.absolutePath)) {
                    loadDirectory(_currentDirectory.value, preserveSelection = !event.isMove)
                }
                if (_isDualPaneMode.value && affectedDirs.contains(_secondaryDirectory.value.absolutePath)) {
                    loadSecondaryDirectory(_secondaryDirectory.value)
                }
            }
        }
    }

    fun setOrientationMode(mode: AppOrientationMode) {
        _orientationMode.value = mode
        prefs.edit().putString("orientation_mode", mode.name).apply()
    }

    fun cycleOrientationMode() {
        val next = when (_orientationMode.value) {
            AppOrientationMode.AUTO -> AppOrientationMode.PORTRAIT
            AppOrientationMode.PORTRAIT -> AppOrientationMode.LANDSCAPE
            AppOrientationMode.LANDSCAPE -> AppOrientationMode.AUTO
        }
        setOrientationMode(next)
    }

    fun setAsDefaultStartupFolder(directory: File) {
        val path = directory.absolutePath
        prefs.edit()
            .putBoolean("start_in_files_by_default", true)
            .putString("default_startup_folder_path", path)
            .apply()
        _startInFilesByDefault.value = true
        _defaultStartupFolderPath.value = path
        val label = directory.name.ifEmpty { "Bộ nhớ trong" }
        _statusMessage.value = "Đã đặt \"$label\" làm mặc định khi mở ứng dụng"
    }

    fun clearDefaultStartupFolder() {
        prefs.edit()
            .putBoolean("start_in_files_by_default", false)
            .remove("default_startup_folder_path")
            .apply()
        _startInFilesByDefault.value = false
        _defaultStartupFolderPath.value = null
        _statusMessage.value = "Đã hủy mở thư mục mặc định khi khởi động"
    }

    fun toggleDefaultStartupFolder(directory: File) {
        val isAlreadyDefault = _startInFilesByDefault.value && _defaultStartupFolderPath.value == directory.absolutePath
        if (isAlreadyDefault) {
            clearDefaultStartupFolder()
        } else {
            setAsDefaultStartupFolder(directory)
        }
    }

    fun setStartInFilesByDefault(enabled: Boolean) {
        if (enabled) {
            val targetPath = _defaultStartupFolderPath.value?.takeIf { File(it).exists() }
                ?: _currentDirectory.value.absolutePath
            setAsDefaultStartupFolder(File(targetPath))
        } else {
            prefs.edit().putBoolean("start_in_files_by_default", false).apply()
            _startInFilesByDefault.value = false
            _statusMessage.value = "Sẽ mở Trang chủ tổng quan khi khởi động ứng dụng"
        }
    }

    fun initFromWindowIntent(startInFiles: Boolean, initialPath: String?) {
        val targetDir = initialPath?.let { File(it) }?.takeIf { it.exists() && it.isDirectory && it.canRead() }
        if (targetDir != null) {
            loadDirectory(targetDir)
        }
        if (startInFiles) {
            _navigationHistory.clear()
            _navigationHistory.add(ScreenDestination.Home)
            _currentScreen.value = ScreenDestination.Files
        }
    }

    fun syncDualPaneSplitForOrientation(isLandscape: Boolean) {
        val target = if (isLandscape) DualPaneSplit.VERTICAL else DualPaneSplit.HORIZONTAL
        if (_dualPaneSplit.value != target) {
            _dualPaneSplit.value = target
        }
    }

    fun navigateTo(destination: ScreenDestination) {
        if (_currentScreen.value != destination) {
            _navigationHistory.add(_currentScreen.value)
            _currentScreen.value = destination
        }
    }

    fun openAnalyzerHub() {
        _analyzerSubView.value = ActiveToolView.None
        _analyzerSelectedCategory.value = null
        _analyzerSelectedFolderPath.value = null
        navigateTo(ScreenDestination.Analyzer)
    }

    fun setAnalyzerSubView(subView: ActiveToolView) {
        _analyzerSubView.value = subView
        if (subView != ActiveToolView.StorageAnalyzer) {
            _analyzerSelectedCategory.value = null
            _analyzerSelectedFolderPath.value = null
        }
    }

    fun setAnalyzerSelectedCategory(category: FileType?) {
        _analyzerSelectedCategory.value = category
        _analyzerSelectedFolderPath.value = null
    }

    fun setAnalyzerSelectedFolderPath(folderPath: String?) {
        _analyzerSelectedFolderPath.value = folderPath
    }

    fun updateAnalyzerStorageSnapshot(snapshot: StorageScanSnapshot) {
        _analyzerStorageSnapshot.value = snapshot
    }

    /**
     * Proper Back navigation:
     * When inside Files (Internal Storage), retraces folder-by-folder in exact reverse order
     * rather than jumping straight out to Home!
     */
    fun navigateBack(): Boolean {
        // If in Files screen:
        if (_currentScreen.value is ScreenDestination.Files) {
            // Cancel search first if active
            if (_searchQuery.value.isNotBlank()) {
                _searchQuery.value = ""
                return true
            }

            val safLoc = _currentSafLocation.value
            if (safLoc != null) {
                if (_safBackStack.isNotEmpty()) {
                    val prevDoc = _safBackStack.removeAt(_safBackStack.size - 1)
                    loadSafDirectory(safLoc.treeUri, prevDoc, preserveSelection = _isMultiSelectMode.value)
                    return true
                }
                val parentSafDoc = SafManager.getParentSafDocumentUri(safLoc.treeUri, safLoc.currentDocUri)
                if (parentSafDoc != null && parentSafDoc != safLoc.currentDocUri) {
                    loadSafDirectory(safLoc.treeUri, parentSafDoc, preserveSelection = _isMultiSelectMode.value)
                    return true
                }
                if (_isMultiSelectMode.value) {
                    clearSelection()
                    return true
                }
                if (_navigationHistory.isNotEmpty()) {
                    _currentScreen.value = _navigationHistory.removeAt(_navigationHistory.size - 1)
                    return true
                }
                return false
            }

            // Pop folder backstack in primary pane (retraces exact folder path entered, preserving selection across directories when in selection mode!)
            if (_directoryBackStack.isNotEmpty()) {
                val previousDir = _directoryBackStack.removeAt(_directoryBackStack.size - 1)
                loadDirectory(previousDir, preserveSelection = _isMultiSelectMode.value)
                return true
            }

            // Exit multi-select mode when at the top of the folder backstack
            if (_isMultiSelectMode.value) {
                clearSelection()
                return true
            }

            // If backstack is empty, check if current directory is a child of root storage
            val parent = _currentDirectory.value.parentFile
            val internalRoot = safeExternalStorageRoot()
            if (parent != null && parent.canRead() && _currentDirectory.value.absolutePath != internalRoot.absolutePath) {
                loadDirectory(parent, preserveSelection = _isMultiSelectMode.value)
                return true
            }

            // At root of storage: pop navigation history if user navigated here from another screen
            if (_navigationHistory.isNotEmpty()) {
                _currentScreen.value = _navigationHistory.removeAt(_navigationHistory.size - 1)
                return true
            }
            return false
        }

        // For sub-screens (TextViewer, ApkInspector, HexViewer, Settings, etc.):
        if (_navigationHistory.isNotEmpty()) {
            _currentScreen.value = _navigationHistory.removeAt(_navigationHistory.size - 1)
            return true
        }

        if (_currentScreen.value !is ScreenDestination.Home) {
            _currentScreen.value = ScreenDestination.Home
            return true
        }

        return false
    }

    fun canNavigateBack(): Boolean {
        if (_currentScreen.value is ScreenDestination.Files) {
            if (_searchQuery.value.isNotBlank()) return true
            if (_isMultiSelectMode.value) return true
            if (_activeCategoryTitle.value != null) return true
            val safLoc = _currentSafLocation.value
            if (safLoc != null) {
                if (_safBackStack.isNotEmpty()) return true
                val parentSafDoc = SafManager.getParentSafDocumentUri(safLoc.treeUri, safLoc.currentDocUri)
                if (parentSafDoc != null && parentSafDoc != safLoc.currentDocUri) return true
                return _navigationHistory.isNotEmpty()
            }
            if (_directoryBackStack.isNotEmpty()) return true
            val parent = _currentDirectory.value.parentFile
            val internalRoot = safeExternalStorageRoot()
            if (parent != null && parent.canRead() && _currentDirectory.value.absolutePath != internalRoot.absolutePath) return true
            return _navigationHistory.isNotEmpty()
        }
        return _currentScreen.value !is ScreenDestination.Home
    }

    fun refreshSafFolders() {
        _persistedSafFolders.value = SafManager.getPersistedSafFolders(getApplication())
    }

    fun refreshStorageVolumes() {
        viewModelScope.launch {
            val volumes = withContext(Dispatchers.IO) {
                FileOperations.getStorageVolumes(getApplication())
            }
            _storageVolumes.value = volumes
        }
    }

    fun refreshStoragePermission(): Boolean {
        refreshSafFolders()
        val granted = StoragePermissionHelper.hasSafAccess(getApplication())
        _hasStoragePermission.value = granted
        return granted
    }

    fun openStorageRoot(directory: File) {
        _directoryBackStack.clear()
        _safBackStack.clear()
        _currentSafLocation.value = null
        _activeCategoryTitle.value = null
        loadDirectory(directory, preserveSelection = _isMultiSelectMode.value)
        navigateTo(ScreenDestination.Files)
    }

    fun openSafRoot(entry: SafManager.SafFolderEntry) {
        _directoryBackStack.clear()
        _safBackStack.clear()
        _activeCategoryTitle.value = null
        loadSafDirectory(entry.treeUri, entry.rootDocUri, preserveSelection = _isMultiSelectMode.value)
        navigateTo(ScreenDestination.Files)
    }

    fun loadSafDirectory(
        treeUri: Uri,
        docUri: Uri,
        preserveSelection: Boolean = false
    ) {
        primaryLoadJob?.cancel()
        _isLoading.value = true
        _activeCategoryTitle.value = null
        if (!preserveSelection) {
            _selectedItems.value = emptySet()
            _isMultiSelectMode.value = false
        }

        val showHidden = _showHiddenFiles.value
        val favorites = _favorites.value
        val sortOption = _sortOption.value
        val context = getApplication<Application>()

        primaryLoadJob = viewModelScope.launch {
            val (items, crumbs, displayName) = withContext(Dispatchers.IO) {
                val rawItems = SafManager.listSafDirectory(context, treeUri, docUri, showHidden, favorites)
                val sorted = sortFileList(rawItems, sortOption)
                val breadcrumbs = SafManager.getSafBreadcrumbs(context, treeUri, docUri)
                val title = breadcrumbs.lastOrNull()?.first
                    ?: SafManager.queryDocumentDisplayName(context, docUri)
                    ?: "Thư mục SAF"
                Triple(sorted, breadcrumbs, title)
            }
            _currentSafLocation.value = SafLocation(
                treeUri = treeUri,
                currentDocUri = docUri,
                displayName = displayName,
                breadcrumbs = crumbs
            )
            _fileItems.value = items
            _isLoading.value = false
        }
    }

    fun enterSafDirectory(docUri: Uri) {
        val currentSaf = _currentSafLocation.value ?: return
        if (currentSaf.currentDocUri != docUri) {
            _safBackStack.add(currentSaf.currentDocUri)
        }
        loadSafDirectory(currentSaf.treeUri, docUri, preserveSelection = _isMultiSelectMode.value)
    }

    fun navigateSafBreadcrumb(docUri: Uri) {
        val currentSaf = _currentSafLocation.value ?: return
        if (currentSaf.currentDocUri == docUri) return
        val existingIdx = _safBackStack.indexOf(docUri)
        if (existingIdx >= 0) {
            while (_safBackStack.size > existingIdx) {
                _safBackStack.removeAt(_safBackStack.size - 1)
            }
        } else {
            _safBackStack.add(currentSaf.currentDocUri)
        }
        loadSafDirectory(currentSaf.treeUri, docUri, preserveSelection = _isMultiSelectMode.value)
    }

    /**
     * Enters a directory and records the previous directory in backstack
     */
    fun enterDirectory(directory: File) {
        _currentSafLocation.value = null
        if (_currentDirectory.value.absolutePath != directory.absolutePath) {
            _directoryBackStack.add(_currentDirectory.value)
        }
        loadDirectory(directory, preserveSelection = _isMultiSelectMode.value)
    }

    fun enterSecondaryDirectory(directory: File) {
        if (_secondaryDirectory.value.absolutePath != directory.absolutePath) {
            _secondaryBackStack.add(_secondaryDirectory.value)
        }
        loadSecondaryDirectory(directory)
    }

    fun loadCategoryFiles(fileType: FileType, categoryTitle: String) {
        _isLoading.value = true
        _activeCategoryTitle.value = categoryTitle
        _selectedItems.value = emptySet()
        _isMultiSelectMode.value = false
        _directoryBackStack.clear()
        _safBackStack.clear()
        _currentSafLocation.value = null
        navigateTo(ScreenDestination.Files)

        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val list = mutableListOf<FileItem>()
                val app = getApplication<Application>()
                val candidateDirs = listOfNotNull(
                    app.filesDir,
                    app.getExternalFilesDir(null),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull(),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }.getOrNull(),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES) }.getOrNull(),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM) }.getOrNull(),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull(),
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES) }.getOrNull(),
                    runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
                ).filter { it.exists() && it.canRead() }.distinctBy { it.absolutePath }

                val seenPaths = mutableSetOf<String>()
                fun scan(dir: File, depth: Int) {
                    if (depth > 3 || list.size >= 250) return
                    dir.listFiles()?.forEach { f ->
                        val name = f.name
                        if (name.startsWith(".")) return@forEach
                        if (f.isDirectory) {
                            scan(f, depth + 1)
                        } else if (seenPaths.add(f.absolutePath)) {
                            val ext = FileUtils.getExtension(name)
                            if (FileUtils.detectFileTypeByExtension(ext) == fileType) {
                                list.add(
                                    FileItem(
                                        name = name,
                                        path = f.absolutePath,
                                        size = f.length(),
                                        lastModified = f.lastModified(),
                                        isDirectory = false,
                                        isFavorite = _favorites.value.contains(f.absolutePath),
                                        fileType = fileType,
                                        mimeType = FileUtils.getMimeTypeForExtension(ext),
                                        extension = ext,
                                        childCount = 0,
                                        isReadable = true,
                                        isWritable = f.canWrite()
                                    )
                                )
                            }
                        }
                    }
                }

                for (dir in candidateDirs) {
                    scan(dir, 0)
                }

                // Also include files from persisted SAF folders
                val safEntries = SafManager.getPersistedSafFolders(app)
                for (entry in safEntries) {
                    if (list.size >= 300) break
                    val safFiles = SafManager.collectSafFilesRecursive(
                        context = app,
                        treeUri = entry.treeUri,
                        folderDocUri = entry.rootDocUri,
                        includeHidden = _showHiddenFiles.value,
                        maxDepth = 4,
                        maxFiles = 200
                    )
                    for (sf in safFiles) {
                        if (list.size >= 300) break
                        val uriStr = sf.uri.toString()
                        if (!seenPaths.add(uriStr)) continue
                        val ext = FileUtils.getExtension(sf.name)
                        if (FileUtils.detectFileTypeByExtension(ext) == fileType) {
                            list.add(
                                FileItem(
                                    name = sf.name,
                                    path = uriStr,
                                    uri = sf.uri,
                                    size = sf.size,
                                    lastModified = sf.lastModified,
                                    isDirectory = false,
                                    isFavorite = _favorites.value.contains(uriStr),
                                    fileType = fileType,
                                    mimeType = sf.mimeType,
                                    extension = ext,
                                    childCount = 0,
                                    isReadable = true,
                                    isWritable = entry.isWritable
                                )
                            )
                        }
                    }
                }
                sortFileList(list, _sortOption.value)
            }
            _fileItems.value = items
            _isLoading.value = false
        }
    }

    private fun countDirChildrenFast(dirPath: Path): Int {
        return try {
            Files.newDirectoryStream(dirPath).use { stream ->
                var count = 0
                val iterator = stream.iterator()
                while (iterator.hasNext()) {
                    iterator.next()
                    count++
                }
                count
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun readDirectoryItemsFast(
        directory: File,
        showHidden: Boolean,
        favorites: Set<String>,
        sortOption: SortOption
    ): List<FileItem> {
        val list = ArrayList<FileItem>(64)
        val dirPath = directory.toPath()
        val nioSucceeded = try {
            Files.newDirectoryStream(dirPath).use { stream ->
                for (entryPath in stream) {
                    val name = entryPath.fileName?.toString() ?: continue
                    if (!showHidden && name.startsWith(".")) continue

                    val attrs = try {
                        val raw = Files.readAttributes(entryPath, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                        if (raw.isSymbolicLink) {
                            runCatching { Files.readAttributes(entryPath, BasicFileAttributes::class.java) }.getOrDefault(raw)
                        } else {
                            raw
                        }
                    } catch (_: Exception) {
                        null
                    }

                    val isDir = attrs?.isDirectory ?: Files.isDirectory(entryPath)
                    val ext = if (isDir) "" else FileUtils.getExtension(name)
                    val type = if (isDir) FileType.FOLDER else FileUtils.detectFileTypeByExtension(ext)
                    val childCount = if (isDir) countDirChildrenFast(entryPath) else 0
                    val fullPath = entryPath.toString()

                    list.add(
                        FileItem(
                            name = name,
                            path = fullPath,
                            size = if (isDir) 0L else (attrs?.size() ?: 0L),
                            lastModified = attrs?.lastModifiedTime()?.toMillis() ?: 0L,
                            isDirectory = isDir,
                            isFavorite = favorites.contains(fullPath),
                            fileType = type,
                            mimeType = if (isDir) "resource/folder" else FileUtils.getMimeTypeForExtension(ext),
                            extension = ext,
                            childCount = childCount,
                            isReadable = true,
                            isWritable = true
                        )
                    )
                }
            }
            true
        } catch (_: Exception) {
            false
        }

        if (!nioSucceeded) {
            val files = directory.listFiles()
            if (files != null) {
                for (f in files) {
                    val name = f.name
                    if (!showHidden && name.startsWith(".")) continue
                    val isDir = f.isDirectory
                    val ext = if (isDir) "" else FileUtils.getExtension(name)
                    val type = if (isDir) FileType.FOLDER else FileUtils.detectFileTypeByExtension(ext)
                    val childCount = if (isDir) (f.list()?.size ?: 0) else 0
                    val fullPath = f.absolutePath

                    list.add(
                        FileItem(
                            name = name,
                            path = fullPath,
                            size = if (isDir) 0L else f.length(),
                            lastModified = f.lastModified(),
                            isDirectory = isDir,
                            isFavorite = favorites.contains(fullPath),
                            fileType = type,
                            mimeType = if (isDir) "resource/folder" else FileUtils.getMimeTypeForExtension(ext),
                            extension = ext,
                            childCount = childCount,
                            isReadable = true,
                            isWritable = true
                        )
                    )
                }
            }
        }
        return sortFileList(list, sortOption)
    }

    fun loadDirectory(directory: File, preserveSelection: Boolean = false) {
        primaryLoadJob?.cancel()
        _currentSafLocation.value = null
        _isLoading.value = true
        _activeCategoryTitle.value = null
        if (!preserveSelection) {
            _selectedItems.value = emptySet()
            _isMultiSelectMode.value = false
        }
        _currentDirectory.value = directory

        val showHidden = _showHiddenFiles.value
        val favorites = _favorites.value
        val sortOption = _sortOption.value

        primaryLoadJob = viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                readDirectoryItemsFast(directory, showHidden, favorites, sortOption)
            }
            _fileItems.value = items
            _isLoading.value = false
        }
    }

    fun loadSecondaryDirectory(directory: File) {
        secondaryLoadJob?.cancel()
        _secondaryLoading.value = true
        _secondaryDirectory.value = directory

        val showHidden = _showHiddenFiles.value
        val favorites = _favorites.value
        val sortOption = _sortOption.value

        secondaryLoadJob = viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                readDirectoryItemsFast(directory, showHidden, favorites, sortOption)
            }
            _secondaryFileItems.value = items
            _secondaryLoading.value = false
        }
    }

    // Dual Pane disabled per user request
    fun toggleDualPane(enable: Boolean? = null) {
        _isDualPaneMode.value = false
    }

    fun toggleDualPaneSplit() {
        _dualPaneSplit.value = if (_dualPaneSplit.value == DualPaneSplit.VERTICAL) {
            DualPaneSplit.HORIZONTAL
        } else {
            DualPaneSplit.VERTICAL
        }
    }

    fun setActivePane(index: Int) {
        _activePaneIndex.value = index
    }

    fun transferFileBetweenPanes(fileItem: FileItem, targetDir: File, isMove: Boolean) {
        transferFilesBetweenPanes(listOf(fileItem), targetDir, isMove)
    }

    fun transferFilesBetweenPanes(items: List<FileItem>, targetDir: File, isMove: Boolean) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (isMove) "Đang di chuyển ${items.size} mục..." else "Đang sao chép ${items.size} mục...",
                totalFiles = items.size
            )

            var successCount = 0
            var skippedCount = 0
            withContext(Dispatchers.IO) {
                targetDir.mkdirs()
                val targetCanonical = runCatching { targetDir.canonicalPath }.getOrDefault(targetDir.absolutePath)
                var lastEmitTime = 0L
                items.forEachIndexed { index, fileItem ->
                    val now = System.currentTimeMillis()
                    if (index == 0 || index == items.lastIndex || now - lastEmitTime >= 50L) {
                        lastEmitTime = now
                        _operationProgress.value = _operationProgress.value.copy(
                            currentFileIndex = index + 1,
                            currentFileName = fileItem.name,
                            progress = (index + 1).toFloat() / items.size.toFloat()
                        )
                    }
                    val src = File(fileItem.path)
                    if (!src.exists()) return@forEachIndexed
                    val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                    val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                    if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                        skippedCount++
                        return@forEachIndexed
                    }
                    if (isMove && srcParentCanonical == targetCanonical) {
                        skippedCount++
                        return@forEachIndexed
                    }

                    val res = try {
                        if (isMove) FileOperations.moveFileOrDirectory(src, targetDir)
                        else FileOperations.copyFileOrDirectory(src, targetDir)
                    } catch (_: Exception) {
                        Result.failure(Exception("Lỗi chuyển tệp"))
                    }
                    if (res.isSuccess) successCount++
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            when {
                successCount > 0 -> {
                    if (_isMultiSelectMode.value) clearSelection()
                    _statusMessage.value = if (items.size == 1) {
                        if (isMove) "Đã di chuyển: ${items.first().name}" else "Đã sao chép: ${items.first().name}"
                    } else {
                        val verb = if (isMove) "Đã di chuyển" else "Đã sao chép"
                        "$verb $successCount/${items.size} mục sang ${targetDir.name}"
                    }
                    loadDirectory(_currentDirectory.value)
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                }
                skippedCount > 0 -> {
                    _statusMessage.value = "Không thể chuyển thư mục vào chính nó hoặc cùng vị trí"
                }
                else -> {
                    _statusMessage.value = "Không thể chuyển tệp (kiểm tra quyền truy cập)"
                }
            }
        }
    }

    fun transferExternalPaths(
        sourcePaths: List<String>,
        targetDir: File,
        isMove: Boolean,
        targetWindowId: String
    ) {
        val uniquePaths = sourcePaths.distinct()
        if (uniquePaths.isEmpty()) return

        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (isMove) "Đang cắt & di chuyển..." else "Đang sao chép...",
                totalFiles = uniquePaths.size
            )

            var successCount = 0
            var skippedSameOrNested = 0
            val succeededPaths = mutableListOf<String>()

            withContext(Dispatchers.IO) {
                targetDir.mkdirs()
                val targetCanonical = runCatching { targetDir.canonicalPath }.getOrDefault(targetDir.absolutePath)

                uniquePaths.forEachIndexed { index, rawPath ->
                    val src = File(rawPath)
                    _operationProgress.value = _operationProgress.value.copy(
                        currentFileIndex = index + 1,
                        currentFileName = src.name,
                        progress = (index + 1).toFloat() / uniquePaths.size.toFloat()
                    )
                    if (!src.exists()) return@forEachIndexed

                    val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                    val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                    // Guard against dropping folder into itself or moving into same directory
                    if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                        skippedSameOrNested++
                        return@forEachIndexed
                    }
                    if (isMove && srcParentCanonical == targetCanonical) {
                        skippedSameOrNested++
                        return@forEachIndexed
                    }

                    val res = if (isMove) {
                        FileOperations.moveFileOrDirectory(src, targetDir)
                    } else {
                        FileOperations.copyFileOrDirectory(src, targetDir)
                    }
                    if (res.isSuccess) {
                        successCount++
                        succeededPaths.add(rawPath)
                    }
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            val targetName = targetDir.name.ifEmpty { "thư mục đích" }
            when {
                successCount > 0 -> {
                    val actionLabel = if (isMove) "Đã cắt & chuyển" else "Đã sao chép"
                    _statusMessage.value = "$actionLabel $successCount/${uniquePaths.size} mục vào $targetName"
                    loadDirectory(_currentDirectory.value)
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                    CrossWindowTransferBus.emit(
                        CrossWindowTransferEvent(
                            sourcePaths = succeededPaths,
                            targetDirectoryPath = targetDir.absolutePath,
                            isMove = isMove,
                            targetWindowId = targetWindowId
                        )
                    )
                }
                skippedSameOrNested > 0 -> {
                    _statusMessage.value = "Không thể chuyển thư mục vào chính nó hoặc cùng vị trí"
                }
                else -> {
                    _statusMessage.value = "Không thể xử lý tệp (kiểm tra quyền lưu trữ)"
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSortOption(option: SortOption) {
        _sortOption.value = option
        _fileItems.value = sortFileList(_fileItems.value, option)
        _secondaryFileItems.value = sortFileList(_secondaryFileItems.value, option)
    }

    private fun sortFileList(list: List<FileItem>, option: SortOption): List<FileItem> {
        if (list.size <= 1) return list
        val fieldComparator: Comparator<FileItem> = when (option.field) {
            SortField.NAME -> Comparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }
            SortField.DATE -> compareBy { it.lastModified }
            SortField.SIZE -> compareBy { it.size }
            SortField.TYPE -> Comparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.extension, b.extension) }
        }
        val orderedField = if (option.order == SortOrder.ASCENDING) fieldComparator else fieldComparator.reversed()
        val combined = Comparator<FileItem> { a, b ->
            val dirCmp = b.isDirectory.compareTo(a.isDirectory)
            if (dirCmp != 0) dirCmp else orderedField.compare(a, b)
        }
        return list.sortedWith(combined)
    }

    fun toggleViewMode() {
        val newMode = !_isGridView.value
        _isGridView.value = newMode
        prefs.edit().putBoolean("is_grid_view", newMode).apply()
    }

    fun toggleGridView() = toggleViewMode()

    fun toggleShowHiddenFiles() {
        val newShow = !_showHiddenFiles.value
        _showHiddenFiles.value = newShow
        prefs.edit().putBoolean("show_hidden_files", newShow).apply()
        val safLoc = _currentSafLocation.value
        if (safLoc != null) {
            loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
        } else {
            loadDirectory(_currentDirectory.value)
        }
        if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
    }

    fun toggleFavorite(fileItem: FileItem) {
        val newFavs = _favorites.value.toMutableSet()
        if (newFavs.contains(fileItem.path)) {
            newFavs.remove(fileItem.path)
        } else {
            newFavs.add(fileItem.path)
        }
        _favorites.value = newFavs
        prefs.edit().putStringSet("favorites", newFavs).apply()

        _fileItems.value = _fileItems.value.map {
            if (it.path == fileItem.path) it.copy(isFavorite = newFavs.contains(it.path)) else it
        }
        _secondaryFileItems.value = _secondaryFileItems.value.map {
            if (it.path == fileItem.path) it.copy(isFavorite = newFavs.contains(it.path)) else it
        }
    }

    fun addRecentFile(file: File) {
        val list = _recentFilePaths.value.toMutableList()
        list.remove(file.absolutePath)
        list.add(0, file.absolutePath)
        val trimmed = list.take(15)
        _recentFilePaths.value = trimmed
        prefs.edit().putString("recent_files", trimmed.joinToString(",")).apply()
    }

    fun enterSelectionMode() {
        _isMultiSelectMode.value = true
    }

    fun toggleSelectionMode() {
        if (_isMultiSelectMode.value) {
            clearSelection()
        } else {
            enterSelectionMode()
        }
    }

    fun toggleSelectItem(item: FileItem) {
        val current = _selectedItems.value
        val updated = if (current.any { it.path == item.path }) {
            current.filterNot { it.path == item.path }.toSet()
        } else {
            current + item
        }
        _selectedItems.value = updated
        _isMultiSelectMode.value = true
    }

    fun removeSelectedPath(path: String) {
        _selectedItems.value = _selectedItems.value.filterNot { it.path == path }.toSet()
    }

    fun selectAll(displayedInActivePane: List<FileItem>? = null) {
        val targetItems = displayedInActivePane ?: if (_isDualPaneMode.value && _activePaneIndex.value == 1) {
            _secondaryFileItems.value
        } else {
            _fileItems.value
        }
        val existingPaths = _selectedItems.value.map { it.path }.toSet()
        val additions = targetItems.filterNot { existingPaths.contains(it.path) }
        _selectedItems.value = _selectedItems.value + additions
        _isMultiSelectMode.value = true
    }

    fun invertSelectionInDirectory(displayedItems: List<FileItem>) {
        val dirPaths = displayedItems.map { it.path }.toSet()
        val currentlySelected = _selectedItems.value
        val selectedPathsInDir = currentlySelected.filter { dirPaths.contains(it.path) }.map { it.path }.toSet()
        val keptFromOtherDirs = currentlySelected.filterNot { dirPaths.contains(it.path) }
        val invertedInDir = displayedItems.filterNot { selectedPathsInDir.contains(it.path) }
        _selectedItems.value = (keptFromOtherDirs + invertedInDir).toSet()
        _isMultiSelectMode.value = true
    }

    fun deselectCurrentDirectory(displayedItems: List<FileItem>) {
        val dirPaths = displayedItems.map { it.path }.toSet()
        _selectedItems.value = _selectedItems.value.filterNot { dirPaths.contains(it.path) }.toSet()
    }

    fun clearSelection() {
        _selectedItems.value = emptySet()
        _isMultiSelectMode.value = false
    }

    fun batchMoveOrCopySelected(
        targetDir: File,
        isMove: Boolean,
        windowInstanceId: String = "batch"
    ) {
        val items = _selectedItems.value.toList()
        if (items.isEmpty()) return

        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (isMove) "Đang di chuyển ${items.size} mục..." else "Đang sao chép ${items.size} mục...",
                totalFiles = items.size
            )

            var successCount = 0
            var skippedCount = 0
            val succeededPaths = mutableListOf<String>()
            val app = getApplication<Application>()
            val safLoc = _currentSafLocation.value

            withContext(Dispatchers.IO) {
                targetDir.mkdirs()
                val targetCanonical = runCatching { targetDir.canonicalPath }.getOrDefault(targetDir.absolutePath)

                items.forEachIndexed { index, item ->
                    _operationProgress.value = _operationProgress.value.copy(
                        currentFileIndex = index + 1,
                        currentFileName = item.name,
                        progress = (index + 1).toFloat() / items.size.toFloat()
                    )
                    if (item.uri != null || SafManager.isSafUriString(item.path)) {
                        val srcUri = item.uri ?: Uri.parse(item.path)
                        val res = SafManager.copySafDocToLocalDir(
                            context = app,
                            treeUri = safLoc?.treeUri,
                            sourceDocUri = srcUri,
                            sourceName = item.name,
                            isDir = item.isDirectory,
                            targetDir = targetDir
                        )
                        if (res.isSuccess) {
                            if (isMove) SafManager.deleteSafDocument(app, srcUri)
                            successCount++
                            succeededPaths.add(item.path)
                        }
                        return@forEachIndexed
                    }

                    val src = File(item.path)
                    if (!src.exists()) return@forEachIndexed

                    val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                    val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                    if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                        skippedCount++
                        return@forEachIndexed
                    }
                    if (isMove && srcParentCanonical == targetCanonical) {
                        skippedCount++
                        return@forEachIndexed
                    }

                    val res = if (isMove) {
                        FileOperations.moveFileOrDirectory(src, targetDir)
                    } else {
                        FileOperations.copyFileOrDirectory(src, targetDir)
                    }
                    if (res.isSuccess) {
                        successCount++
                        succeededPaths.add(item.path)
                    }
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            val targetName = targetDir.name.ifEmpty { targetDir.absolutePath }
            when {
                successCount > 0 -> {
                    clearSelection()
                    val verb = if (isMove) "Đã di chuyển" else "Đã sao chép"
                    val skipNote = if (skippedCount > 0) " (bỏ qua $skippedCount mục trùng/lồng)" else ""
                    _statusMessage.value = "$verb $successCount/${items.size} mục vào $targetName$skipNote"
                    if (safLoc != null) {
                        loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                    } else {
                        loadDirectory(_currentDirectory.value)
                    }
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                    CrossWindowTransferBus.emit(
                        CrossWindowTransferEvent(
                            sourcePaths = succeededPaths,
                            targetDirectoryPath = targetDir.absolutePath,
                            isMove = isMove,
                            targetWindowId = windowInstanceId
                        )
                    )
                }
                skippedCount > 0 -> {
                    _statusMessage.value = "Không thể chuyển thư mục vào chính nó hoặc cùng thư mục hiện tại"
                }
                else -> {
                    _statusMessage.value = "Không thể xử lý tệp (kiểm tra quyền truy cập)"
                }
            }
        }
    }

    fun setClipboard(action: ClipboardAction) {
        if (_selectedItems.value.isNotEmpty()) {
            _clipboard.value = ClipboardState(action = action, items = _selectedItems.value.toList())
            clearSelection()
            _statusMessage.value = "Đã lưu ${_clipboard.value?.items?.size} tệp vào khay nhớ tạm"
        }
    }

    fun setClipboardItems(action: ClipboardAction, items: List<FileItem>) {
        if (items.isEmpty()) return
        _clipboard.value = ClipboardState(action = action, items = items)
        val verb = if (action == ClipboardAction.COPY) "sao chép" else "cắt"
        val label = if (items.size == 1) items.first().name else "${items.size} mục"
        _statusMessage.value = "Đã $verb \"$label\" — mở thư mục đích và chọn Dán"
    }

    fun clearClipboard() {
        _clipboard.value = null
    }

    fun pasteClipboard(targetDirectory: File = _currentDirectory.value) {
        val clip = _clipboard.value ?: return
        val safTarget = if (targetDirectory == _currentDirectory.value) _currentSafLocation.value else null
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (clip.action == ClipboardAction.COPY) "Đang sao chép..." else "Đang di chuyển...",
                totalFiles = clip.items.size
            )

            var successCount = 0
            var skippedSameOrNested = 0
            val app = getApplication<Application>()
            withContext(Dispatchers.IO) {
                if (safTarget != null) {
                    clip.items.forEachIndexed { index, item ->
                        _operationProgress.value = _operationProgress.value.copy(
                            currentFileIndex = index + 1,
                            currentFileName = item.name,
                            progress = if (clip.items.isNotEmpty()) (index + 1).toFloat() / clip.items.size.toFloat() else 1f
                        )
                        val res = if (item.uri != null || SafManager.isSafUriString(item.path)) {
                            val srcUri = item.uri ?: Uri.parse(item.path)
                            if (srcUri == safTarget.currentDocUri) {
                                skippedSameOrNested++
                                Result.failure(IllegalArgumentException("Same directory"))
                            } else {
                                val copyRes = SafManager.copySafDocToSafDir(
                                    context = app,
                                    sourceTreeUri = _currentSafLocation.value?.treeUri,
                                    sourceDocUri = srcUri,
                                    sourceName = item.name,
                                    isDir = item.isDirectory,
                                    mimeType = item.mimeType,
                                    targetDirUri = safTarget.currentDocUri
                                )
                                if (copyRes.isSuccess && clip.action == ClipboardAction.CUT) {
                                    SafManager.deleteSafDocument(app, srcUri)
                                }
                                copyRes
                            }
                        } else {
                            val src = File(item.path)
                            if (!src.exists()) return@forEachIndexed
                            val copyRes = SafManager.copyLocalFileOrDirToSaf(app, src, safTarget.currentDocUri)
                            if (copyRes.isSuccess && clip.action == ClipboardAction.CUT) {
                                FileOperations.deleteRecursively(src)
                            }
                            copyRes
                        }
                        if (res.isSuccess) successCount++
                    }
                } else {
                    targetDirectory.mkdirs()
                    val targetCanonical = runCatching { targetDirectory.canonicalPath }.getOrDefault(targetDirectory.absolutePath)
                    clip.items.forEachIndexed { index, item ->
                        _operationProgress.value = _operationProgress.value.copy(
                            currentFileIndex = index + 1,
                            currentFileName = item.name,
                            progress = if (clip.items.isNotEmpty()) (index + 1).toFloat() / clip.items.size.toFloat() else 1f
                        )
                        if (item.uri != null || SafManager.isSafUriString(item.path)) {
                            val srcUri = item.uri ?: Uri.parse(item.path)
                            val res = SafManager.copySafDocToLocalDir(
                                context = app,
                                treeUri = _currentSafLocation.value?.treeUri,
                                sourceDocUri = srcUri,
                                sourceName = item.name,
                                isDir = item.isDirectory,
                                targetDir = targetDirectory
                            )
                            if (res.isSuccess) {
                                if (clip.action == ClipboardAction.CUT) {
                                    SafManager.deleteSafDocument(app, srcUri)
                                }
                                successCount++
                            }
                            return@forEachIndexed
                        }

                        val src = File(item.path)
                        if (!src.exists()) return@forEachIndexed
                        val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                        val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                        if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                            skippedSameOrNested++
                            return@forEachIndexed
                        }
                        if (clip.action == ClipboardAction.CUT && srcParentCanonical == targetCanonical) {
                            skippedSameOrNested++
                            return@forEachIndexed
                        }

                        val res = if (clip.action == ClipboardAction.COPY) {
                            FileOperations.copyFileOrDirectory(src, targetDirectory)
                        } else {
                            FileOperations.moveFileOrDirectory(src, targetDirectory)
                        }
                        if (res.isSuccess) successCount++
                    }
                }
            }

            val targetName = safTarget?.displayName ?: targetDirectory.name.ifEmpty { targetDirectory.absolutePath }
            when {
                successCount > 0 -> {
                    val verb = if (clip.action == ClipboardAction.COPY) "Đã sao chép" else "Đã di chuyển"
                    _statusMessage.value = "$verb $successCount mục vào $targetName"
                    if (clip.action == ClipboardAction.CUT) clearClipboard()
                    if (safTarget != null) {
                        loadSafDirectory(safTarget.treeUri, safTarget.currentDocUri)
                    } else {
                        loadDirectory(_currentDirectory.value)
                    }
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                }
                skippedSameOrNested > 0 -> {
                    _statusMessage.value = "Không thể dán thư mục vào chính nó hoặc cùng vị trí"
                }
                else -> {
                    _statusMessage.value = "Không thể xử lý tệp"
                }
            }
            _operationProgress.value = OperationProgress(isRunning = false)
        }
    }

    fun moveOrCopyItems(
        items: List<FileItem>,
        targetDir: File,
        isMove: Boolean,
        windowInstanceId: String = "picker"
    ) {
        if (items.isEmpty()) return
        if (items.size == 1 && !(_isMultiSelectMode.value && _selectedItems.value.any { it.path == items.first().path })) {
            moveOrCopySingleItem(items.first(), targetDir, isMove)
            return
        }
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (isMove) "Đang di chuyển ${items.size} mục..." else "Đang sao chép ${items.size} mục...",
                totalFiles = items.size
            )

            var successCount = 0
            var skippedCount = 0
            val succeededPaths = mutableListOf<String>()
            val app = getApplication<Application>()
            val safLoc = _currentSafLocation.value

            withContext(Dispatchers.IO) {
                targetDir.mkdirs()
                val targetCanonical = runCatching { targetDir.canonicalPath }.getOrDefault(targetDir.absolutePath)
                var lastEmitTime = 0L

                items.forEachIndexed { index, item ->
                    val now = System.currentTimeMillis()
                    if (index == 0 || index == items.lastIndex || now - lastEmitTime >= 50L) {
                        lastEmitTime = now
                        _operationProgress.value = _operationProgress.value.copy(
                            currentFileIndex = index + 1,
                            currentFileName = item.name,
                            progress = (index + 1).toFloat() / items.size.toFloat()
                        )
                    }
                    if (item.uri != null || SafManager.isSafUriString(item.path)) {
                        val srcUri = item.uri ?: Uri.parse(item.path)
                        val res = SafManager.copySafDocToLocalDir(
                            context = app,
                            treeUri = safLoc?.treeUri,
                            sourceDocUri = srcUri,
                            sourceName = item.name,
                            isDir = item.isDirectory,
                            targetDir = targetDir
                        )
                        if (res.isSuccess) {
                            if (isMove) SafManager.deleteSafDocument(app, srcUri)
                            successCount++
                            succeededPaths.add(item.path)
                        }
                        return@forEachIndexed
                    }

                    val src = File(item.path)
                    if (!src.exists()) return@forEachIndexed

                    val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                    val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                    if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                        skippedCount++
                        return@forEachIndexed
                    }
                    if (isMove && srcParentCanonical == targetCanonical) {
                        skippedCount++
                        return@forEachIndexed
                    }

                    val res = if (isMove) {
                        FileOperations.moveFileOrDirectory(src, targetDir)
                    } else {
                        FileOperations.copyFileOrDirectory(src, targetDir)
                    }
                    if (res.isSuccess) {
                        successCount++
                        succeededPaths.add(item.path)
                    }
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            val targetName = targetDir.name.ifEmpty { targetDir.absolutePath }
            when {
                successCount > 0 -> {
                    if (_isMultiSelectMode.value) clearSelection()
                    val verb = if (isMove) "Đã di chuyển" else "Đã sao chép"
                    val skipNote = if (skippedCount > 0) " (bỏ qua $skippedCount mục trùng/lồng)" else ""
                    _statusMessage.value = "$verb $successCount/${items.size} mục vào $targetName$skipNote"
                    if (safLoc != null) {
                        loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                    } else {
                        loadDirectory(_currentDirectory.value)
                    }
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                    CrossWindowTransferBus.emit(
                        CrossWindowTransferEvent(
                            sourcePaths = succeededPaths,
                            targetDirectoryPath = targetDir.absolutePath,
                            isMove = isMove,
                            targetWindowId = windowInstanceId
                        )
                    )
                }
                skippedCount > 0 -> {
                    _statusMessage.value = "Không thể chuyển thư mục vào chính nó hoặc cùng vị trí"
                }
                else -> {
                    _statusMessage.value = "Không thể xử lý tệp (kiểm tra quyền truy cập)"
                }
            }
        }
    }

    fun moveOrCopySingleItem(item: FileItem, targetDir: File, isMove: Boolean) {
        val app = getApplication<Application>()
        val safLoc = _currentSafLocation.value
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = if (isMove) "Đang di chuyển ${item.name}..." else "Đang sao chép ${item.name}...",
                totalFiles = 1,
                currentFileIndex = 1,
                currentFileName = item.name,
                progress = 0.5f
            )
            var skipped = false
            val ok = withContext(Dispatchers.IO) {
                if (item.uri != null || SafManager.isSafUriString(item.path)) {
                    val srcUri = item.uri ?: Uri.parse(item.path)
                    val res = SafManager.copySafDocToLocalDir(
                        context = app,
                        treeUri = safLoc?.treeUri,
                        sourceDocUri = srcUri,
                        sourceName = item.name,
                        isDir = item.isDirectory,
                        targetDir = targetDir
                    )
                    if (res.isSuccess && isMove) {
                        SafManager.deleteSafDocument(app, srcUri)
                    }
                    return@withContext res.isSuccess
                }

                val src = File(item.path)
                if (!src.exists()) return@withContext false
                targetDir.mkdirs()
                val targetCanonical = runCatching { targetDir.canonicalPath }.getOrDefault(targetDir.absolutePath)
                val srcCanonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
                val srcParentCanonical = runCatching { src.parentFile?.canonicalPath }.getOrNull()

                if (src.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith(srcCanonical + File.separator))) {
                    skipped = true
                    return@withContext false
                }
                if (isMove && srcParentCanonical == targetCanonical) {
                    skipped = true
                    return@withContext false
                }

                val res = if (isMove) {
                    FileOperations.moveFileOrDirectory(src, targetDir)
                } else {
                    FileOperations.copyFileOrDirectory(src, targetDir)
                }
                res.isSuccess
            }
            _operationProgress.value = OperationProgress(isRunning = false)
            val targetName = targetDir.name.ifEmpty { targetDir.absolutePath }
            when {
                ok -> {
                    _statusMessage.value = if (isMove) "Đã di chuyển ${item.name} vào $targetName" else "Đã sao chép ${item.name} vào $targetName"
                    if (safLoc != null) {
                        loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                    } else {
                        loadDirectory(_currentDirectory.value)
                    }
                    if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                }
                skipped -> {
                    _statusMessage.value = "Không thể chuyển thư mục vào chính nó hoặc cùng vị trí"
                }
                else -> {
                    _statusMessage.value = "Không thể xử lý tệp (kiểm tra quyền truy cập)"
                }
            }
        }
    }

    fun openFile(fileItem: FileItem) {
        if (fileItem.uri != null || SafManager.isSafUriString(fileItem.path)) {
            val uri = fileItem.uri ?: Uri.parse(fileItem.path)
            if (fileItem.isDirectory) {
                _activeCategoryTitle.value = null
                enterSafDirectory(uri)
                navigateTo(ScreenDestination.Files)
                return
            }
            viewModelScope.launch {
                _operationProgress.value = OperationProgress(
                    isRunning = true,
                    title = "Đang đọc ${fileItem.name} qua SAF...",
                    totalFiles = 1,
                    currentFileIndex = 1,
                    currentFileName = fileItem.name,
                    progress = 0.5f
                )
                val cachedRes = SafManager.materializeSafUriToCache(getApplication(), uri, fileItem.name)
                _operationProgress.value = OperationProgress(isRunning = false)
                cachedRes.onSuccess { localFile ->
                    openLocalFileInViewer(localFile, fileItem.fileType, fileItem.extension)
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Không thể mở tệp SAF"
                }
            }
            return
        }

        val file = File(fileItem.path)
        if (!file.exists()) {
            _statusMessage.value = "Tệp không tồn tại"
            return
        }

        if (fileItem.isDirectory) {
            _activeCategoryTitle.value = null
            enterDirectory(file)
            navigateTo(ScreenDestination.Files)
            return
        }

        addRecentFile(file)
        openLocalFileInViewer(file, fileItem.fileType, fileItem.extension)
    }

    fun handlePickedSafFile(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val meta = withContext(Dispatchers.IO) { SafManager.querySingleDocumentInfo(app, uri) }
            val fileName = meta?.displayName ?: "saf_document"
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang mở $fileName qua SAF...",
                totalFiles = 1,
                currentFileIndex = 1,
                currentFileName = fileName,
                progress = 0.5f
            )
            val cachedRes = SafManager.materializeSafUriToCache(app, uri, fileName)
            _operationProgress.value = OperationProgress(isRunning = false)
            cachedRes.onSuccess { localFile ->
                val ext = FileUtils.getExtension(localFile.name)
                val detectedType = FileUtils.detectFileType(localFile)
                openLocalFileInViewer(localFile, detectedType, ext)
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Không thể mở tệp đã chọn qua SAF"
            }
        }
    }

    private fun openLocalFileInViewer(file: File, fileType: FileType, extension: String) {
        when (fileType) {
            FileType.APK -> navigateTo(ScreenDestination.ApkInspector(file))
            FileType.DATABASE -> navigateTo(ScreenDestination.SqliteViewer(file))
            FileType.ARCHIVE -> navigateTo(ScreenDestination.ArchiveViewer(file))
            FileType.TEXT_CODE -> {
                if (extension == "ts" && !FileUtils.isLikelyTextFile(file)) {
                    navigateTo(ScreenDestination.MediaViewer(file, FileType.VIDEO))
                } else {
                    navigateTo(ScreenDestination.TextViewer(file))
                }
            }
            FileType.IMAGE, FileType.AUDIO, FileType.VIDEO -> navigateTo(ScreenDestination.MediaViewer(file, fileType))
            FileType.GAME_DATA -> {
                when (extension) {
                    "obb", "zip" -> navigateTo(ScreenDestination.ArchiveViewer(file))
                    "db", "sqlite" -> navigateTo(ScreenDestination.SqliteViewer(file))
                    "json", "xml", "txt", "ini", "cfg", "txs", "ts", "css", "bat" -> navigateTo(ScreenDestination.TextViewer(file))
                    "dat" -> {
                        if (FileUtils.isLikelyTextFile(file)) {
                            navigateTo(ScreenDestination.TextViewer(file))
                        } else {
                            navigateTo(ScreenDestination.HexViewer(file))
                        }
                    }
                    else -> navigateTo(ScreenDestination.HexViewer(file))
                }
            }
            else -> {
                if (FileUtils.isLikelyTextFile(file)) {
                    navigateTo(ScreenDestination.TextViewer(file))
                } else {
                    navigateTo(ScreenDestination.HexViewer(file))
                }
            }
        }
    }

    fun createFolder(name: String, inSecondaryPane: Boolean = false) {
        val safLoc = if (!inSecondaryPane) _currentSafLocation.value else null
        if (safLoc != null) {
            viewModelScope.launch {
                val res = SafManager.createSafFolder(getApplication(), safLoc.currentDocUri, name)
                if (res.isSuccess) {
                    _statusMessage.value = "Đã tạo thư mục: $name"
                    loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                } else {
                    _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể tạo thư mục qua SAF"
                }
            }
            return
        }
        val target = if (inSecondaryPane) _secondaryDirectory.value else _currentDirectory.value
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                FileOperations.createNewFolder(target, name)
            }
            if (res.isSuccess) {
                _statusMessage.value = "Đã tạo thư mục: $name"
                if (inSecondaryPane) loadSecondaryDirectory(target) else loadDirectory(target)
            } else {
                _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể tạo thư mục"
            }
        }
    }

    fun createFile(name: String, inSecondaryPane: Boolean = false) {
        val safLoc = if (!inSecondaryPane) _currentSafLocation.value else null
        if (safLoc != null) {
            viewModelScope.launch {
                val res = SafManager.createSafFile(getApplication(), safLoc.currentDocUri, name)
                if (res.isSuccess) {
                    _statusMessage.value = "Đã tạo tệp: $name"
                    loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                } else {
                    _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể tạo tệp qua SAF"
                }
            }
            return
        }
        val target = if (inSecondaryPane) _secondaryDirectory.value else _currentDirectory.value
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                FileOperations.createNewFile(target, name)
            }
            if (res.isSuccess) {
                _statusMessage.value = "Đã tạo tệp: $name"
                if (inSecondaryPane) loadSecondaryDirectory(target) else loadDirectory(target)
            } else {
                _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể tạo tệp"
            }
        }
    }

    fun renameFile(item: FileItem, newName: String) {
        if (item.uri != null || SafManager.isSafUriString(item.path)) {
            val uri = item.uri ?: Uri.parse(item.path)
            val safLoc = _currentSafLocation.value
            viewModelScope.launch {
                val res = SafManager.renameSafDocument(getApplication(), uri, newName)
                if (res.isSuccess) {
                    _statusMessage.value = "Đã đổi tên thành công"
                    if (safLoc != null) {
                        loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                    } else {
                        loadDirectory(_currentDirectory.value)
                    }
                } else {
                    _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể đổi tên qua SAF"
                }
            }
            return
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                FileOperations.rename(File(item.path), newName)
            }
            if (res.isSuccess) {
                _statusMessage.value = "Đã đổi tên thành công"
                loadDirectory(_currentDirectory.value)
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
            } else {
                _statusMessage.value = res.exceptionOrNull()?.message ?: "Không thể đổi tên tệp"
            }
        }
    }

    fun deleteItems(items: List<FileItem>) {
        if (items.isEmpty()) return
        if (items.size == 1 && !(_isMultiSelectMode.value && _selectedItems.value.any { it.path == items.first().path })) {
            deleteSingleFile(items.first())
            return
        }

        val safLoc = _currentSafLocation.value
        val app = getApplication<Application>()
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang xóa ${items.size} mục...",
                totalFiles = items.size
            )

            var deletedCount = 0
            val deletedPaths = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                var lastEmitTime = 0L
                items.forEachIndexed { index, item ->
                    val now = System.currentTimeMillis()
                    if (index == 0 || index == items.lastIndex || now - lastEmitTime >= 50L) {
                        lastEmitTime = now
                        _operationProgress.value = _operationProgress.value.copy(
                            currentFileIndex = index + 1,
                            currentFileName = item.name,
                            progress = if (items.isNotEmpty()) (index + 1).toFloat() / items.size.toFloat() else 1f
                        )
                    }
                    val res = if (item.uri != null || SafManager.isSafUriString(item.path)) {
                        SafManager.deleteSafDocument(app, item.uri ?: Uri.parse(item.path))
                    } else {
                        FileOperations.deleteRecursively(File(item.path))
                    }
                    if (res.isSuccess && res.getOrDefault(false)) {
                        deletedCount++
                        deletedPaths.add(item.path)
                    }
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            if (_isMultiSelectMode.value) clearSelection()
            _statusMessage.value = "Đã xóa $deletedCount/${items.size} tệp/thư mục"
            if (safLoc != null) {
                loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
            } else {
                loadDirectory(_currentDirectory.value)
            }
            if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
            if (deletedPaths.isNotEmpty() && safLoc == null) {
                CrossWindowTransferBus.emit(
                    CrossWindowTransferEvent(
                        sourcePaths = deletedPaths,
                        targetDirectoryPath = _currentDirectory.value.absolutePath,
                        isMove = true,
                        targetWindowId = "batch_delete"
                    )
                )
            }
        }
    }

    fun deleteSelectedItems() {
        val items = _selectedItems.value.toList()
        deleteItems(items)
    }

    fun deleteSingleFile(item: FileItem) {
        val safLoc = _currentSafLocation.value
        val app = getApplication<Application>()
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                if (item.uri != null || SafManager.isSafUriString(item.path)) {
                    SafManager.deleteSafDocument(app, item.uri ?: Uri.parse(item.path))
                } else {
                    FileOperations.deleteRecursively(File(item.path))
                }
            }
            if (res.isSuccess && res.getOrDefault(false)) {
                _statusMessage.value = "Đã xóa ${item.name}"
                if (safLoc != null) {
                    loadSafDirectory(safLoc.treeUri, safLoc.currentDocUri)
                } else {
                    loadDirectory(_currentDirectory.value)
                }
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
            } else {
                _statusMessage.value = "Không thể xóa tệp"
            }
        }
    }

    fun createZipFromSelected(archiveName: String) {
        val items = _selectedItems.value.toList()
        if (items.isEmpty()) return

        val targetZip = File(_currentDirectory.value, if (archiveName.endsWith(".zip")) archiveName else "$archiveName.zip")
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang nén tệp...",
                totalFiles = items.size
            )

            val res = withContext(Dispatchers.IO) {
                ArchiveManager.createZip(
                    sourceFiles = items.map { File(it.path) },
                    destinationZip = targetZip,
                    onProgress = { progress, name ->
                        _operationProgress.value = _operationProgress.value.copy(
                            progress = progress,
                            currentFileName = name
                        )
                    }
                )
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            clearSelection()
            if (res.isSuccess) {
                _statusMessage.value = "Đã tạo tệp nén: ${targetZip.name}"
                loadDirectory(_currentDirectory.value)
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
            } else {
                _statusMessage.value = "Lỗi khi nén: ${res.exceptionOrNull()?.message}"
            }
        }
    }

    fun createArchiveFromFiles(
        sourceFiles: List<File>,
        config: ArchiveCompressionConfig
    ) {
        if (sourceFiles.isEmpty()) {
            _statusMessage.value = "Không có tệp nguồn nào để nén"
            return
        }

        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang tạo tệp lưu trữ (${config.format.displayName})...",
                totalFiles = sourceFiles.size
            )

            val res = withContext(Dispatchers.IO) {
                ArchiveManager.createArchive(
                    sourceFiles = sourceFiles,
                    config = config,
                    onProgress = { progress, name ->
                        _operationProgress.value = _operationProgress.value.copy(
                            progress = progress,
                            currentFileName = name
                        )
                    }
                )
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            clearSelection()
            if (res.isSuccess) {
                val created = res.getOrNull().orEmpty()
                val label = when {
                    created.size > 1 -> "${created.size} tệp (${created.first().name}...)"
                    created.size == 1 -> created.first().name
                    else -> config.archiveFileName
                }
                _statusMessage.value = "Đã nén thành công: $label tại ${config.destinationDir.name}"
                loadDirectory(_currentDirectory.value)
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                CrossWindowTransferBus.emit(
                    CrossWindowTransferEvent(
                        sourcePaths = sourceFiles.map { it.absolutePath },
                        targetDirectoryPath = config.destinationDir.absolutePath,
                        isMove = false,
                        targetWindowId = "archive_create"
                    )
                )
            } else {
                _statusMessage.value = "Lỗi khi nén: ${res.exceptionOrNull()?.message}"
            }
        }
    }

    fun extractArchiveToDirectory(
        archiveFile: File,
        targetDir: File,
        password: String? = null,
        onPasswordRequired: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang giải nén ${archiveFile.name}...",
                totalFiles = 1
            )

            val res = withContext(Dispatchers.IO) {
                ArchiveManager.extractAll(
                    archiveFile = archiveFile,
                    targetDir = targetDir,
                    password = password,
                    onProgress = { progress, name ->
                        _operationProgress.value = _operationProgress.value.copy(
                            progress = progress,
                            currentFileName = name
                        )
                    }
                )
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            if (res.isSuccess) {
                val count = res.getOrDefault(0)
                _statusMessage.value = "Đã giải nén $count mục vào ${targetDir.name}"
                loadDirectory(_currentDirectory.value)
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                CrossWindowTransferBus.emit(
                    CrossWindowTransferEvent(
                        sourcePaths = listOf(archiveFile.absolutePath),
                        targetDirectoryPath = targetDir.absolutePath,
                        isMove = false,
                        targetWindowId = "archive_extract"
                    )
                )
            } else {
                val err = res.exceptionOrNull()
                if (err is ArchivePasswordRequiredException && onPasswordRequired != null) {
                    onPasswordRequired()
                } else {
                    _statusMessage.value = "Lỗi giải nén: ${err?.message}"
                }
            }
        }
    }

    fun extractArchivesToDirectory(
        archiveFiles: List<File>,
        targetDir: File,
        onPasswordRequired: ((File) -> Unit)? = null
    ) {
        if (archiveFiles.isEmpty()) return
        if (archiveFiles.size == 1) {
            val single = archiveFiles.first()
            extractArchiveToDirectory(single, targetDir) {
                onPasswordRequired?.invoke(single)
            }
            return
        }

        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                isRunning = true,
                title = "Đang giải nén ${archiveFiles.size} tệp lưu trữ...",
                totalFiles = archiveFiles.size
            )

            var totalExtracted = 0
            var succeededArchives = 0
            var passwordNeededFile: File? = null

            withContext(Dispatchers.IO) {
                targetDir.mkdirs()
                archiveFiles.forEachIndexed { idx, archive ->
                    _operationProgress.value = _operationProgress.value.copy(
                        currentFileIndex = idx + 1,
                        currentFileName = archive.name,
                        progress = (idx + 1).toFloat() / archiveFiles.size.toFloat()
                    )
                    val res = ArchiveManager.extractAll(
                        archiveFile = archive,
                        targetDir = targetDir,
                        password = null
                    )
                    if (res.isSuccess) {
                        succeededArchives++
                        totalExtracted += res.getOrDefault(0)
                    } else if (res.exceptionOrNull() is ArchivePasswordRequiredException && passwordNeededFile == null) {
                        passwordNeededFile = archive
                    }
                }
            }

            _operationProgress.value = OperationProgress(isRunning = false)
            if (succeededArchives > 0) {
                _statusMessage.value = "Đã giải nén $succeededArchives/${archiveFiles.size} tệp nén ($totalExtracted mục) vào ${targetDir.name}"
                loadDirectory(_currentDirectory.value)
                if (_isDualPaneMode.value) loadSecondaryDirectory(_secondaryDirectory.value)
                CrossWindowTransferBus.emit(
                    CrossWindowTransferEvent(
                        sourcePaths = archiveFiles.map { it.absolutePath },
                        targetDirectoryPath = targetDir.absolutePath,
                        isMove = false,
                        targetWindowId = "archive_extract"
                    )
                )
            }
            passwordNeededFile?.let { onPasswordRequired?.invoke(it) }
        }
    }

    fun handleSafUri(uri: Uri, openAfterGrant: Boolean = false) {
        val app = getApplication<Application>()
        SafManager.takePersistableUriPermission(app, uri)
        refreshSafFolders()
        _hasStoragePermission.value = StoragePermissionHelper.hasSafAccess(app)
        refreshStorageVolumes()
        _statusMessage.value = "Đã cấp quyền truy cập thư mục qua SAF"
        if (openAfterGrant) {
            val entry = _persistedSafFolders.value.find { it.treeUri == uri }
                ?: SafManager.SafFolderEntry(
                    treeUri = uri,
                    rootDocUri = SafManager.buildTreeRootDocumentUri(uri),
                    rootDocId = "",
                    displayName = "Thư mục SAF",
                    isWritable = true
                )
            openSafRoot(entry)
        }
    }

    fun revokeSafFolder(treeUri: Uri) {
        val app = getApplication<Application>()
        SafManager.releaseSafUriPermission(app, treeUri)
        refreshSafFolders()
        _hasStoragePermission.value = StoragePermissionHelper.hasSafAccess(app)
        if (_currentSafLocation.value?.treeUri == treeUri) {
            _currentSafLocation.value = null
            _safBackStack.clear()
            loadDirectory(_currentDirectory.value)
        }
        _statusMessage.value = "Đã thu hồi quyền thư mục SAF"
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
