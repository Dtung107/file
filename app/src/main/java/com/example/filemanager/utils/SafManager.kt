package com.example.filemanager.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.filemanager.model.FileItem
import com.example.filemanager.model.FileType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object SafManager {

    private const val PREFS_NAME = "file_manager_saf_prefs"
    private const val KEY_SAVED_URI = "saved_saf_uri"
    private const val KEY_SAVED_URIS = "saved_saf_uris"

    data class SafFolderEntry(
        val treeUri: Uri,
        val rootDocUri: Uri,
        val rootDocId: String,
        val displayName: String,
        val isWritable: Boolean
    )

    data class SafDocumentMeta(
        val uri: Uri,
        val displayName: String,
        val mimeType: String,
        val size: Long,
        val lastModified: Long,
        val isDirectory: Boolean
    )

    data class SafCollectedFile(
        val uri: Uri,
        val name: String,
        val size: Long,
        val lastModified: Long,
        val mimeType: String,
        val relativeFolderPath: String
    )

    fun isSafUriString(path: String?): Boolean {
        return !path.isNullOrBlank() && path.startsWith("content://", ignoreCase = true)
    }

    fun takePersistableUriPermission(context: Context, uri: Uri): Boolean {
        val readWriteFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val granted = try {
            context.contentResolver.takePersistableUriPermission(uri, readWriteFlags)
            true
        } catch (_: Exception) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            } catch (_: Exception) {
                false
            }
        }
        saveSafUri(context, uri)
        return granted
    }

    fun releaseSafUriPermission(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.releasePersistableUriPermission(treeUri, flags)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = getSavedUriStrings(context).toMutableSet()
        existing.remove(treeUri.toString())
        val editor = prefs.edit()
        editor.putStringSet(KEY_SAVED_URIS, existing)
        if (prefs.getString(KEY_SAVED_URI, null) == treeUri.toString()) {
            val next = existing.firstOrNull()
            if (next != null) editor.putString(KEY_SAVED_URI, next) else editor.remove(KEY_SAVED_URI)
        }
        editor.apply()
    }

    fun saveSafUri(context: Context, uri: Uri) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = getSavedUriStrings(context).toMutableSet()
        updated.add(uri.toString())
        prefs.edit()
            .putString(KEY_SAVED_URI, uri.toString())
            .putStringSet(KEY_SAVED_URIS, updated)
            .apply()
    }

    private fun getSavedUriStrings(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_SAVED_URIS, null)?.toMutableSet() ?: mutableSetOf()
        val single = prefs.getString(KEY_SAVED_URI, null)
        if (!single.isNullOrBlank()) {
            set.add(single)
        }
        return set
    }

    fun getSavedSafUri(context: Context): Uri? {
        val persisted = getPersistedSafFolders(context).firstOrNull()?.treeUri
        if (persisted != null) return persisted
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uriStr = prefs.getString(KEY_SAVED_URI, null) ?: return null
        return runCatching { Uri.parse(uriStr) }.getOrNull()
    }

    fun hasAnySafFolderGranted(context: Context): Boolean {
        return getPersistedSafFolders(context).isNotEmpty()
    }

    fun getPersistedSafFolders(context: Context): List<SafFolderEntry> {
        val persistedPerms = runCatching {
            context.contentResolver.persistedUriPermissions
        }.getOrDefault(emptyList())

        val result = mutableListOf<SafFolderEntry>()
        val seen = mutableSetOf<String>()

        for (perm in persistedPerms) {
            if (!perm.isReadPermission) continue
            val treeUri = perm.uri
            val key = treeUri.toString()
            if (!seen.add(key)) continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val rootDocUri = runCatching {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            }.getOrNull() ?: continue

            val label = resolveFriendlyRootLabel(context, rootDocUri, rootDocId)
            result.add(
                SafFolderEntry(
                    treeUri = treeUri,
                    rootDocUri = rootDocUri,
                    rootDocId = rootDocId,
                    displayName = label,
                    isWritable = perm.isWritePermission
                )
            )
        }
        return result
    }

    private fun resolveFriendlyRootLabel(context: Context, rootDocUri: Uri, rootDocId: String): String {
        val queriedName = queryDocumentDisplayName(context, rootDocUri)
        if (!queriedName.isNullOrBlank()) {
            return when {
                rootDocId == "primary:" -> "Bộ nhớ trong ($queriedName)"
                rootDocId.endsWith(":") && !rootDocId.startsWith("primary:") -> "Thẻ nhớ / OTG ($queriedName)"
                else -> queriedName
            }
        }
        return when {
            rootDocId == "primary:" -> "Bộ nhớ trong (SAF)"
            rootDocId.startsWith("primary:") -> rootDocId.removePrefix("primary:").substringAfterLast('/').ifBlank { "Thư mục SAF" }
            else -> rootDocId.substringAfter(':').substringAfterLast('/').ifBlank { "Thư mục SAF" }
        }
    }

    fun buildTreeRootDocumentUri(treeUri: Uri): Uri {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    }

    fun queryDocumentDisplayName(context: Context, docUri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val docNameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val openableIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val name = when {
                        docNameIdx >= 0 -> cursor.getString(docNameIdx)
                        openableIdx >= 0 -> cursor.getString(openableIdx)
                        else -> null
                    }
                    name?.takeIf { it.isNotBlank() }
                } else null
            }
        }.getOrNull()
    }

    fun querySingleDocumentInfo(context: Context, uri: Uri): SafDocumentMeta? {
        return runCatching {
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            var name: String? = null
            var mime: String? = null
            var size = 0L
            var lastMod = 0L

            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (mimeIdx >= 0) mime = cursor.getString(mimeIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) lastMod = cursor.getLong(modIdx)
                }
            }

            if (name.isNullOrBlank()) {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) name = c.getString(nIdx)
                        if (sIdx >= 0 && !c.isNull(sIdx) && size == 0L) size = c.getLong(sIdx)
                    }
                }
            }

            val resolvedMime = mime ?: context.contentResolver.getType(uri) ?: "*/*"
            val resolvedName = name?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                ?: "document"

            SafDocumentMeta(
                uri = uri,
                displayName = resolvedName,
                mimeType = resolvedMime,
                size = size,
                lastModified = lastMod,
                isDirectory = resolvedMime == DocumentsContract.Document.MIME_TYPE_DIR
            )
        }.getOrNull()
    }

    fun getSafBreadcrumbs(
        context: Context,
        treeUri: Uri,
        currentDocUri: Uri
    ): List<Pair<String, Uri>> {
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()
        val currentDocId = runCatching { DocumentsContract.getDocumentId(currentDocUri) }.getOrNull()
            ?: treeDocId
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val rootLabel = resolveFriendlyRootLabel(context, rootDocUri, treeDocId)

        if (currentDocId == treeDocId) {
            return listOf(rootLabel to rootDocUri)
        }

        // Standard ExternalStorageProvider pattern: "primary:Folder/SubFolder"
        val treePrefix = treeDocId.substringBefore(':', "")
        val currentPrefix = currentDocId.substringBefore(':', "")
        if (treeDocId.contains(':') && currentDocId.contains(':') && treePrefix == currentPrefix) {
            val treeRel = treeDocId.substringAfter(':').trim('/')
            val currentRel = currentDocId.substringAfter(':').trim('/')
            if (treeRel.isEmpty() || currentRel.startsWith("$treeRel/")) {
                val extraRel = if (treeRel.isEmpty()) currentRel else currentRel.removePrefix("$treeRel/")
                val parts = extraRel.split('/').filter { it.isNotBlank() }
                val crumbs = mutableListOf(rootLabel to rootDocUri)
                var runningRel = treeRel
                for (part in parts) {
                    runningRel = if (runningRel.isEmpty()) part else "$runningRel/$part"
                    val segDocId = "$treePrefix:$runningRel"
                    val segUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, segDocId)
                    crumbs.add(part to segUri)
                }
                return crumbs
            }
        }

        val currentLabel = queryDocumentDisplayName(context, currentDocUri)
            ?: currentDocId.substringAfterLast('/').substringAfterLast(':')
        return listOf(rootLabel to rootDocUri, currentLabel to currentDocUri)
    }

    fun getParentSafDocumentUri(treeUri: Uri, currentDocUri: Uri): Uri? {
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val currentDocId = runCatching { DocumentsContract.getDocumentId(currentDocUri) }.getOrNull() ?: return null
        if (currentDocId == treeDocId) return null

        val treePrefix = treeDocId.substringBefore(':', "")
        val currentPrefix = currentDocId.substringBefore(':', "")
        if (currentDocId.contains(':') && treePrefix == currentPrefix) {
            val rel = currentDocId.substringAfter(':').trim('/')
            val parentRel = rel.substringBeforeLast('/', "")
            val parentDocId = "$treePrefix:$parentRel"
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        }
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
    }

    fun listSafDirectory(
        context: Context,
        treeUri: Uri,
        folderDocUri: Uri,
        showHidden: Boolean,
        favorites: Set<String>
    ): List<FileItem> {
        val parentDocId = runCatching { DocumentsContract.getDocumentId(folderDocUri) }
            .getOrElse { DocumentsContract.getTreeDocumentId(treeUri) }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )

        val items = ArrayList<FileItem>(64)
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                    if (!showHidden && name.startsWith(".")) continue

                    val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "*/*" else "*/*"
                    val isDir = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (!isDir && sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val docUriStr = docUri.toString()
                    val ext = if (isDir) "" else FileUtils.getExtension(name)
                    val fileType = if (isDir) FileType.FOLDER else FileUtils.detectFileTypeByExtension(ext)
                    val resolvedMime = if (isDir) "resource/folder" else {
                        if (mimeType == "*/*" || mimeType == "application/octet-stream") {
                            FileUtils.getMimeTypeForExtension(ext)
                        } else {
                            mimeType
                        }
                    }

                    val writable = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0 ||
                        (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 ||
                        (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0

                    items.add(
                        FileItem(
                            name = name,
                            path = docUriStr,
                            uri = docUri,
                            size = size,
                            lastModified = lastMod,
                            isDirectory = isDir,
                            isFavorite = favorites.contains(docUriStr),
                            fileType = fileType,
                            mimeType = resolvedMime,
                            extension = ext,
                            childCount = -1,
                            isReadable = true,
                            isWritable = writable
                        )
                    )
                }
            }
        }
        return items
    }

    suspend fun createSafFolder(context: Context, parentDocUri: Uri, name: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = name.trim()
                if (trimmed.isEmpty()) {
                    return@withContext Result.failure(IllegalArgumentException("Tên thư mục không được rỗng"))
                }
                val created = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    trimmed
                )
                if (created != null) Result.success(created)
                else Result.failure(IllegalStateException("Không thể tạo thư mục qua SAF"))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun createSafFile(
        context: Context,
        parentDocUri: Uri,
        name: String,
        mimeType: String? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Tên tệp không được rỗng"))
            }
            val resolvedMime = mimeType ?: FileUtils.getMimeType(trimmed).let {
                if (it == "*/*") "application/octet-stream" else it
            }
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                resolvedMime,
                trimmed
            )
            if (created != null) Result.success(created)
            else Result.failure(IllegalStateException("Không thể tạo tệp qua SAF"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameSafDocument(context: Context, docUri: Uri, newName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = newName.trim()
                if (trimmed.isEmpty()) {
                    return@withContext Result.failure(IllegalArgumentException("Tên mới không hợp lệ"))
                }
                val renamed = DocumentsContract.renameDocument(context.contentResolver, docUri, trimmed)
                if (renamed != null) Result.success(renamed)
                else Result.failure(IllegalStateException("Không thể đổi tên qua SAF"))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteSafDocument(context: Context, docUri: Uri): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val deleted = DocumentsContract.deleteDocument(context.contentResolver, docUri)
                Result.success(deleted)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun copyLocalFileOrDirToSaf(
        context: Context,
        source: File,
        targetDirUri: Uri
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            if (!source.exists()) {
                return@withContext Result.failure(IllegalArgumentException("Tệp nguồn không tồn tại"))
            }
            if (source.isDirectory) {
                val createdDir = DocumentsContract.createDocument(
                    context.contentResolver,
                    targetDirUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    source.name
                ) ?: return@withContext Result.failure(IllegalStateException("Không thể tạo thư mục SAF đích"))

                source.listFiles()?.forEach { child ->
                    copyLocalFileOrDirToSaf(context, child, createdDir).getOrThrow()
                }
                Result.success(createdDir)
            } else {
                val mime = FileUtils.getMimeType(source.name).let {
                    if (it == "*/*") "application/octet-stream" else it
                }
                val targetUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    targetDirUri,
                    mime,
                    source.name
                ) ?: return@withContext Result.failure(IllegalStateException("Không thể tạo tệp SAF đích"))

                FileInputStream(source).use { fis ->
                    context.contentResolver.openOutputStream(targetUri)?.use { os ->
                        fis.copyTo(os, 64 * 1024)
                    } ?: return@withContext Result.failure(IllegalStateException("Không mở được luồng ghi SAF"))
                }
                Result.success(targetUri)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun copySafDocToLocalDir(
        context: Context,
        treeUri: Uri?,
        sourceDocUri: Uri,
        sourceName: String,
        isDir: Boolean,
        targetDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            targetDir.mkdirs()
            val target = uniqueLocalFile(targetDir, sourceName)
            if (isDir) {
                target.mkdirs()
                val effectiveTree = treeUri ?: sourceDocUri
                val children = listSafDirectory(context, effectiveTree, sourceDocUri, showHidden = true, favorites = emptySet())
                for (child in children) {
                    val childUri = child.uri ?: Uri.parse(child.path)
                    copySafDocToLocalDir(context, effectiveTree, childUri, child.name, child.isDirectory, target).getOrThrow()
                }
                Result.success(target)
            } else {
                context.contentResolver.openInputStream(sourceDocUri)?.use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Không mở được luồng đọc SAF"))
                Result.success(target)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun copySafDocToSafDir(
        context: Context,
        sourceTreeUri: Uri?,
        sourceDocUri: Uri,
        sourceName: String,
        isDir: Boolean,
        mimeType: String,
        targetDirUri: Uri
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            if (isDir) {
                val createdDir = DocumentsContract.createDocument(
                    context.contentResolver,
                    targetDirUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    sourceName
                ) ?: return@withContext Result.failure(IllegalStateException("Không thể tạo thư mục SAF đích"))

                val effectiveTree = sourceTreeUri ?: sourceDocUri
                val children = listSafDirectory(context, effectiveTree, sourceDocUri, showHidden = true, favorites = emptySet())
                for (child in children) {
                    val childUri = child.uri ?: Uri.parse(child.path)
                    copySafDocToSafDir(context, effectiveTree, childUri, child.name, child.isDirectory, child.mimeType, createdDir).getOrThrow()
                }
                Result.success(createdDir)
            } else {
                val effectiveMime = if (mimeType == "*/*" || mimeType == "resource/folder") "application/octet-stream" else mimeType
                val targetUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    targetDirUri,
                    effectiveMime,
                    sourceName
                ) ?: return@withContext Result.failure(IllegalStateException("Không thể tạo tệp SAF đích"))

                context.contentResolver.openInputStream(sourceDocUri)?.use { input ->
                    context.contentResolver.openOutputStream(targetUri)?.use { output ->
                        input.copyTo(output, 64 * 1024)
                    } ?: return@withContext Result.failure(IllegalStateException("Không mở được luồng ghi SAF"))
                } ?: return@withContext Result.failure(IllegalStateException("Không mở được luồng đọc SAF"))
                Result.success(targetUri)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun materializeSafUriToCache(
        context: Context,
        uri: Uri,
        fallbackName: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val meta = querySingleDocumentInfo(context, uri)
            val safeName = (meta?.displayName ?: fallbackName ?: "saf_file")
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .ifBlank { "saf_file" }
            val bucketHash = Integer.toHexString(uri.toString().hashCode())
            val cacheDir = File(context.cacheDir, "saf_viewer/$bucketHash").apply { mkdirs() }
            val outFile = File(cacheDir, safeName)

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Không thể đọc nội dung tệp SAF"))

            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun collectSafFilesRecursive(
        context: Context,
        treeUri: Uri,
        folderDocUri: Uri = buildTreeRootDocumentUri(treeUri),
        includeHidden: Boolean = false,
        maxDepth: Int = 6,
        maxFiles: Int = 500
    ): List<SafCollectedFile> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<SafCollectedFile>()
        val queue = ArrayDeque<Triple<Uri, String, Int>>()
        queue.addLast(Triple(folderDocUri, "", 0))

        while (queue.isNotEmpty() && collected.size < maxFiles) {
            val (dirUri, relPath, depth) = queue.removeFirst()
            val children = listSafDirectory(context, treeUri, dirUri, showHidden = includeHidden, favorites = emptySet())
            for (item in children) {
                if (collected.size >= maxFiles) break
                val childUri = item.uri ?: Uri.parse(item.path)
                if (item.isDirectory) {
                    if (depth < maxDepth) {
                        val nextRel = if (relPath.isEmpty()) item.name else "$relPath/${item.name}"
                        queue.addLast(Triple(childUri, nextRel, depth + 1))
                    }
                } else {
                    collected.add(
                        SafCollectedFile(
                            uri = childUri,
                            name = item.name,
                            size = item.size,
                            lastModified = item.lastModified,
                            mimeType = item.mimeType,
                            relativeFolderPath = relPath.ifEmpty { "Thư mục gốc SAF" }
                        )
                    )
                }
            }
        }
        collected
    }

    private fun uniqueLocalFile(destDir: File, fileName: String): File {
        var file = File(destDir, fileName)
        if (!file.exists()) return file
        val base = file.nameWithoutExtension
        val ext = file.extension
        val suffix = if (ext.isNotEmpty()) ".$ext" else ""
        var count = 1
        while (file.exists()) {
            file = File(destDir, "${base}_$count$suffix")
            count++
        }
        return file
    }
}
