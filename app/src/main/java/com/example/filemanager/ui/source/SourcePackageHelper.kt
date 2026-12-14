package com.example.filemanager.ui.source

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

internal const val BUNDLED_SOURCE_ASSET = "filemanagerpro-updated-source.zip"
internal const val EXPORT_FILE_NAME = "FileManagerPro-Source-Updated.zip"

enum class SourcePackageOrigin(val label: String) {
    BUNDLED_ASSET("Gói đóng gói sẵn trong APK"),
    INTERNAL_EXPORTS("Bản sao lưu nội bộ ứng dụng"),
    DEVICE_DOWNLOADS("Tệp dự phòng trong Download/"),
    CUSTOM_IMPORTED("Tệp .ZIP đã chọn thủ công"),
    GITHUB_DOWNLOAD("Đã đồng bộ từ GitHub"),
    NONE("Chưa tìm thấy gói mã nguồn")
}

data class PackagedEntryInfo(
    val path: String,
    val sizeBytes: Long
)

data class PackagedSourceSummary(
    val totalFiles: Int = 0,
    val totalUncompressedBytes: Long = 0L,
    val zipBytes: Long = 0L,
    val highlightedFiles: List<PackagedEntryInfo> = emptyList(),
    val isReady: Boolean = false,
    val origin: SourcePackageOrigin = SourcePackageOrigin.NONE,
    val sourceFile: File? = null,
    val hasBundledAsset: Boolean = false,
    val deviceBackupFile: File? = null
)

object SourcePackageHelper {

    fun internalExportFile(context: Context): File {
        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        return File(exportDir, EXPORT_FILE_NAME)
    }

    fun publicDownloadFile(): File? {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?: return null
        return File(downloadsDir, EXPORT_FILE_NAME)
    }

    fun findDeviceBackupZip(context: Context): File? {
        val candidates = mutableListOf<File>()
        publicDownloadFile()?.takeIf { it.isFile && it.length() > 0L }?.let { candidates.add(it) }

        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        downloadsDir?.listFiles()?.filter { f ->
            f.isFile && f.length() > 0L && f.extension.equals("zip", ignoreCase = true) &&
                (f.name.contains("FileManagerPro", ignoreCase = true) ||
                    f.name.contains("filemanagerpro", ignoreCase = true))
        }?.sortedByDescending { it.lastModified() }?.let { candidates.addAll(it) }

        internalExportFile(context).takeIf { it.isFile && it.length() > 0L }?.let { candidates.add(it) }

        return candidates.firstOrNull { f ->
            inspectZipStreamSummary(f.inputStream(), f.length(), SourcePackageOrigin.DEVICE_DOWNLOADS, f).isReady
        }
    }

    fun inspectAvailableSourcePackage(
        context: Context,
        preferredFile: File? = null,
        preferredOrigin: SourcePackageOrigin = SourcePackageOrigin.CUSTOM_IMPORTED
    ): PackagedSourceSummary {
        // Check bundled asset first
        val assetSummary = try {
            val zipBytesArray = context.assets.open(BUNDLED_SOURCE_ASSET).use { it.readBytes() }
            inspectZipBytes(
                bytes = zipBytesArray,
                origin = SourcePackageOrigin.BUNDLED_ASSET,
                sourceFile = null
            )
        } catch (_: Exception) {
            PackagedSourceSummary(isReady = false)
        }

        val deviceBackup = findDeviceBackupZip(context)

        if (preferredFile != null && preferredFile.isFile && preferredFile.length() > 0L) {
            val preferredSummary = inspectZipFile(preferredFile, preferredOrigin)
            if (preferredSummary.isReady) {
                return preferredSummary.copy(
                    hasBundledAsset = assetSummary.isReady,
                    deviceBackupFile = deviceBackup ?: preferredFile
                )
            }
        }

        if (assetSummary.isReady) {
            return assetSummary.copy(
                hasBundledAsset = true,
                deviceBackupFile = deviceBackup
            )
        }

        // Fallback to local device backup (Download/ or internal exports/)
        if (deviceBackup != null) {
            val inferredOrigin = if (deviceBackup.absolutePath.startsWith(context.filesDir.absolutePath)) {
                SourcePackageOrigin.INTERNAL_EXPORTS
            } else {
                SourcePackageOrigin.DEVICE_DOWNLOADS
            }
            val backupSummary = inspectZipFile(deviceBackup, inferredOrigin)
            if (backupSummary.isReady) {
                return backupSummary.copy(
                    hasBundledAsset = false,
                    deviceBackupFile = deviceBackup
                )
            }
        }

        return PackagedSourceSummary(
            isReady = false,
            origin = SourcePackageOrigin.NONE,
            hasBundledAsset = false,
            deviceBackupFile = null
        )
    }

    fun inspectZipFile(
        zipFile: File,
        origin: SourcePackageOrigin = SourcePackageOrigin.DEVICE_DOWNLOADS
    ): PackagedSourceSummary {
        if (!zipFile.isFile || !zipFile.canRead() || zipFile.length() <= 0L) {
            return PackagedSourceSummary(isReady = false)
        }
        return try {
            zipFile.inputStream().buffered().use { stream ->
                inspectZipStreamSummary(stream, zipFile.length(), origin, zipFile)
            }
        } catch (_: Exception) {
            PackagedSourceSummary(isReady = false)
        }
    }

    internal fun inspectZipBytes(
        bytes: ByteArray,
        origin: SourcePackageOrigin,
        sourceFile: File?
    ): PackagedSourceSummary {
        if (bytes.isEmpty()) return PackagedSourceSummary(isReady = false)
        return bytes.inputStream().use { stream ->
            inspectZipStreamSummary(stream, bytes.size.toLong(), origin, sourceFile)
        }
    }

    private fun inspectZipStreamSummary(
        inputStream: InputStream,
        zipSizeBytes: Long,
        origin: SourcePackageOrigin,
        sourceFile: File?
    ): PackagedSourceSummary {
        return try {
            val allEntries = mutableListOf<PackagedEntryInfo>()
            var totalUncompressed = 0L
            val buffer = ByteArray(8192)

            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        var sz = entry.size
                        if (sz < 0L) {
                            var counted = 0L
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                counted += read
                            }
                            sz = counted
                        }
                        totalUncompressed += sz
                        allEntries.add(PackagedEntryInfo(entry.name, sz))
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val prioritized = allEntries.sortedWith(
                compareBy<PackagedEntryInfo>(
                    { !(it.path.startsWith(".github") || it.path.contains("keystore") || it.path.endsWith("gradle.properties")) },
                    { !(it.path.endsWith(".kt") || it.path.endsWith(".kts")) },
                    { it.path }
                )
            ).take(40)

            PackagedSourceSummary(
                totalFiles = allEntries.size,
                totalUncompressedBytes = totalUncompressed,
                zipBytes = zipSizeBytes,
                highlightedFiles = prioritized,
                isReady = allEntries.isNotEmpty(),
                origin = if (allEntries.isNotEmpty()) origin else SourcePackageOrigin.NONE,
                sourceFile = sourceFile,
                hasBundledAsset = origin == SourcePackageOrigin.BUNDLED_ASSET && allEntries.isNotEmpty()
            )
        } catch (_: Exception) {
            PackagedSourceSummary(isReady = false)
        }
    }

    fun prepareWorkingZipCopy(context: Context, preferredSourceFile: File? = null): File? {
        val localFile = internalExportFile(context)

        // 1. Prefer bundled asset if present in APK
        try {
            context.assets.open(BUNDLED_SOURCE_ASSET).use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (localFile.exists() && localFile.length() > 0L) {
                return localFile
            }
        } catch (_: Exception) {
        }

        // 2. Fallback to preferredFile or existing backup on device
        val fallback = preferredSourceFile?.takeIf { it.isFile && it.length() > 0L }
            ?: findDeviceBackupZip(context)
            ?: return null

        if (fallback.absolutePath == localFile.absolutePath) {
            return localFile
        }
        return try {
            fallback.copyTo(localFile, overwrite = true)
            localFile
        } catch (_: Exception) {
            fallback
        }
    }

    fun exportSourceZipToDevice(
        context: Context,
        preferredSourceFile: File? = null
    ): Pair<File, String>? {
        val localCopy = prepareWorkingZipCopy(context, preferredSourceFile) ?: return null
        return mirrorZipToDownloads(context, localCopy)
    }

    fun mirrorZipToDownloads(context: Context, sourceZip: File): Pair<File, String> {
        return try {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (publicDownloads != null && (publicDownloads.exists() || publicDownloads.mkdirs()) && publicDownloads.canWrite()) {
                val target = File(publicDownloads, EXPORT_FILE_NAME)
                if (sourceZip.absolutePath != target.absolutePath) {
                    sourceZip.copyTo(target, overwrite = true)
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.absolutePath),
                    arrayOf("application/zip"),
                    null
                )
                return target to "Download/$EXPORT_FILE_NAME (${target.absolutePath})"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, EXPORT_FILE_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceZip.inputStream().use { it.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return sourceZip to "Download/$EXPORT_FILE_NAME"
                }
            }
            sourceZip to sourceZip.absolutePath
        } catch (_: Exception) {
            sourceZip to sourceZip.absolutePath
        }
    }

    fun writeZipToUri(
        context: Context,
        targetUri: Uri,
        preferredSourceFile: File? = null
    ): Pair<File, String>? {
        val localCopy = prepareWorkingZipCopy(context, preferredSourceFile) ?: return null
        return try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                localCopy.inputStream().use { it.copyTo(out) }
            } ?: return null
            val display = targetUri.lastPathSegment ?: EXPORT_FILE_NAME
            localCopy to display
        } catch (_: Exception) {
            null
        }
    }

    fun importZipFromUri(context: Context, sourceUri: Uri): File? {
        return try {
            val targetFile = internalExportFile(context)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (!inspectZipFile(targetFile, SourcePackageOrigin.CUSTOM_IMPORTED).isReady) {
                return null
            }
            targetFile
        } catch (_: Exception) {
            null
        }
    }

    fun shareExportedZip(context: Context, zipFile: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, EXPORT_FILE_NAME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ mã nguồn cập nhật (.ZIP)"))
        } catch (_: Exception) {
        }
    }
}
