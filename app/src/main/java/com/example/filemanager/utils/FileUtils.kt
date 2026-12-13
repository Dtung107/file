package com.example.filemanager.utils

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.filemanager.model.FileType
import java.io.File
import java.util.Locale

object FileUtils {

    private val APK_EXTENSIONS = setOf("apk", "xapk", "apks", "apkm")
    private val DB_EXTENSIONS = setOf("db", "sqlite", "sqlite3", "sqlitedb")
    private val ARCHIVE_EXTENSIONS = setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "txz", "lz4", "zst", "zstd")
    private val GAME_DATA_EXTENSIONS = setOf(
        "obb", "pak", "asset", "assets", "bundle", "unity3d", "sav", "save", "dat",
        "bin", "res", "raw", "resource", "wad", "bsp", "vpk", "vfs"
    )
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "heic", "tiff")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "flv", "wmv", "m4v")
    private val AUDIO_EXTENSIONS = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma")
    private val TEXT_CODE_EXTENSIONS = setOf(
        "txt", "json", "xml", "html", "htm", "css", "js", "ts", "txs", "tsx", "jsx",
        "py", "java", "kt", "kts", "c", "cpp", "h", "hpp", "cs", "php", "sh", "bat",
        "cmd", "ps1", "vbs", "ini", "cfg", "conf", "log", "csv", "tsv", "md", "markdown",
        "yaml", "yml", "toml", "env", "properties", "gradle", "sql", "lua", "rb", "go", "rs"
    )
    private val DOCUMENT_EXTENSIONS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "epub")
    private val BINARY_EXTENSIONS = setOf("bin", "dat", "blob", "raw", "dex", "so", "dll", "exe", "class")

    private val MULTI_TAR_EXTS = arrayOf("tar.gz", "tar.bz2", "tar.xz", "tar.lz4", "tar.zstd", "tar.zst")

    fun getExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        if (lastDot < 0 || lastDot >= fileName.length - 1) return ""
        val lower = fileName.lowercase(Locale.ROOT)
        if (lower.contains(".tar.")) {
            for (m in MULTI_TAR_EXTS) {
                if (lower.endsWith(".$m")) return m
            }
        }
        return lower.substring(lastDot + 1)
    }

    fun fileToFileItem(file: File): com.example.filemanager.model.FileItem {
        val isDir = file.isDirectory
        val name = file.name
        val ext = if (isDir) "" else getExtension(name)
        val type = if (isDir) FileType.FOLDER else detectFileTypeByExtension(ext)
        val count = if (isDir) (file.list()?.size ?: 0) else 0
        return com.example.filemanager.model.FileItem(
            name = name,
            path = file.absolutePath,
            size = if (isDir) 0L else file.length(),
            lastModified = file.lastModified(),
            isDirectory = isDir,
            fileType = type,
            mimeType = if (isDir) "resource/folder" else getMimeTypeForExtension(ext),
            extension = ext,
            childCount = count,
            isReadable = true,
            isWritable = true
        )
    }

    fun isLikelyTextFile(file: File): Boolean {
        if (!file.exists() || file.isDirectory || file.length() == 0L) return true
        return try {
            file.inputStream().use { stream ->
                val buffer = ByteArray(minOf(file.length(), 1024L).toInt())
                val read = stream.read(buffer)
                if (read <= 0) return true
                var nullCount = 0
                for (i in 0 until read) {
                    val b = buffer[i].toInt()
                    if (b == 0) nullCount++
                }
                // If contains almost no null bytes, likely text
                nullCount == 0
            }
        } catch (e: Exception) {
            true
        }
    }

    fun detectFileType(file: File): FileType {
        if (file.isDirectory) return FileType.FOLDER
        val ext = getExtension(file.name)
        if (ext == "ts") {
            // Check if MPEG-TS video or TypeScript text file
            return if (!isLikelyTextFile(file)) FileType.VIDEO else FileType.TEXT_CODE
        }
        if (ext == "dat") {
            return if (isLikelyTextFile(file)) FileType.TEXT_CODE else FileType.GAME_DATA
        }
        return detectFileTypeByExtension(ext)
    }

    fun detectFileTypeFast(fileName: String, isDirectory: Boolean): FileType {
        if (isDirectory) return FileType.FOLDER
        return detectFileTypeByExtension(getExtension(fileName))
    }

    fun detectFileTypeByExtension(ext: String): FileType {
        val lower = ext.lowercase(Locale.ROOT)
        if (lower.startsWith("tar.")) return FileType.ARCHIVE
        return when {
            APK_EXTENSIONS.contains(lower) -> FileType.APK
            DB_EXTENSIONS.contains(lower) -> FileType.DATABASE
            ARCHIVE_EXTENSIONS.contains(lower) -> FileType.ARCHIVE
            IMAGE_EXTENSIONS.contains(lower) -> FileType.IMAGE
            VIDEO_EXTENSIONS.contains(lower) -> FileType.VIDEO
            AUDIO_EXTENSIONS.contains(lower) -> FileType.AUDIO
            TEXT_CODE_EXTENSIONS.contains(lower) -> FileType.TEXT_CODE
            DOCUMENT_EXTENSIONS.contains(lower) -> FileType.DOCUMENT
            GAME_DATA_EXTENSIONS.contains(lower) -> FileType.GAME_DATA
            BINARY_EXTENSIONS.contains(lower) -> FileType.BINARY
            else -> FileType.UNKNOWN
        }
    }

    fun getMimeTypeForExtension(ext: String): String {
        if (ext.isEmpty()) return "*/*"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return mime ?: when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "db", "sqlite", "sqlite3" -> "application/x-sqlite3"
            "json" -> "application/json"
            "log", "ini", "cfg" -> "text/plain"
            "md" -> "text/markdown"
            else -> "*/*"
        }
    }

    fun getMimeType(fileName: String): String {
        return getMimeTypeForExtension(getExtension(fileName))
    }

    fun openWithExternalApp(context: Context, file: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val mime = getMimeType(file.name)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Mở bằng"))
            true
        } catch (e: Exception) {
            false
        }
    }

    fun openExternalUrl(context: Context, url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareFile(context: Context, file: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val mime = getMimeType(file.name)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Chia sẻ tệp").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun shareFiles(context: Context, files: List<File>): Boolean {
        val shareable = files.filter { it.exists() && it.isFile }
        if (shareable.isEmpty()) return false
        if (shareable.size == 1) return shareFile(context, shareable.first())
        return try {
            val uris = ArrayList<Uri>(shareable.size)
            val mimeTypes = mutableSetOf<String>()
            val authority = "${context.packageName}.fileprovider"
            for (file in shareable) {
                uris.add(FileProvider.getUriForFile(context, authority, file))
                mimeTypes.add(getMimeType(file.name))
            }
            val commonMime = when {
                mimeTypes.size == 1 -> mimeTypes.first()
                mimeTypes.all { it != "*/*" && it.contains('/') } -> {
                    val tops = mimeTypes.map { it.substringBefore('/') }.toSet()
                    if (tops.size == 1) "${tops.first()}/*" else "*/*"
                }
                else -> "*/*"
            }
            val clip = ClipData(
                ClipDescription("Chia sẻ ${shareable.size} tệp", arrayOf(commonMime)),
                ClipData.Item(uris.first())
            )
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Chia sẻ ${shareable.size} tệp").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun shareFileItems(context: Context, items: List<com.example.filemanager.model.FileItem>): Boolean {
        val shareable = items.filter { !it.isDirectory }
        if (shareable.isEmpty()) return false
        return try {
            val uris = ArrayList<Uri>(shareable.size)
            val mimeTypes = mutableSetOf<String>()
            val authority = "${context.packageName}.fileprovider"

            for (item in shareable) {
                val uri = item.uri ?: if (SafManager.isSafUriString(item.path)) {
                    Uri.parse(item.path)
                } else {
                    val f = File(item.path)
                    if (!f.exists() || !f.isFile) continue
                    FileProvider.getUriForFile(context, authority, f)
                }
                uris.add(uri)
                mimeTypes.add(if (item.mimeType.isNotBlank() && item.mimeType != "resource/folder") item.mimeType else getMimeType(item.name))
            }

            if (uris.isEmpty()) return false
            val commonMime = when {
                mimeTypes.size == 1 -> mimeTypes.first()
                mimeTypes.all { it != "*/*" && it.contains('/') } -> {
                    val tops = mimeTypes.map { it.substringBefore('/') }.toSet()
                    if (tops.size == 1) "${tops.first()}/*" else "*/*"
                }
                else -> "*/*"
            }

            if (uris.size == 1) {
                val singleUri = uris.first()
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = commonMime
                    putExtra(Intent.EXTRA_STREAM, singleUri)
                    clipData = ClipData.newUri(context.contentResolver, shareable.first().name, singleUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(intent, "Chia sẻ tệp").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } else {
                val clip = ClipData(
                    ClipDescription("Chia sẻ ${uris.size} tệp", arrayOf(commonMime)),
                    ClipData.Item(uris.first())
                )
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = commonMime
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    clipData = clip
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(intent, "Chia sẻ ${uris.size} tệp").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Reads up to the first [maxBytes] of a file to check file header magic numbers
     */
    fun readHeaderBytes(file: File, maxBytes: Int = 16): ByteArray? {
        return try {
            if (!file.exists() || file.isDirectory || !file.canRead()) return null
            file.inputStream().use { stream ->
                val buffer = ByteArray(maxBytes)
                val read = stream.read(buffer, 0, maxBytes)
                if (read > 0) buffer.copyOf(read) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun identifyHeaderMagic(header: ByteArray): String {
        if (header.isEmpty()) return "File rỗng"
        val hex = header.joinToString("") { "%02X".format(it) }

        return when {
            hex.startsWith("89504E47") -> "PNG Image"
            hex.startsWith("FFD8FF") -> "JPEG Image"
            hex.startsWith("47494638") -> "GIF Image"
            hex.startsWith("52494646") && hex.length >= 24 && hex.substring(16, 24) == "57454250" -> "WEBP Image"
            hex.startsWith("504B0304") -> "ZIP / APK / JAR Archive"
            hex.startsWith("377ABCAF271C") -> "7-Zip Archive"
            hex.startsWith("526172211A07") -> "RAR Archive"
            hex.startsWith("1F8B") -> "GZIP Compressed Stream"
            hex.startsWith("425A68") -> "BZIP2 Archive"
            hex.startsWith("FD377A585A00") -> "XZ Archive"
            hex.startsWith("53514C69746520666F726D6174203300") -> "SQLite 3 Database"
            hex.startsWith("6465780A") -> "Android DEX Executable"
            hex.startsWith("7F454C46") -> "ELF Executable / Shared Object (.so)"
            hex.startsWith("25504446") -> "PDF Document"
            hex.startsWith("4F676753") -> "OGG Audio"
            hex.startsWith("494433") || hex.startsWith("FFF") -> "MP3 Audio"
            hex.startsWith("664C6143") -> "FLAC Audio"
            // Unity Assets magic "UnityFS"
            String(header.take(7).toByteArray()) == "UnityFS" -> "Unity Game Asset Bundle (UnityFS)"
            String(header.take(8).toByteArray()) == "UnityWeb" -> "Unity Game Asset (UnityWeb)"
            // Unreal PAK
            hex.startsWith("E1126F5A") || hex.endsWith("5A6F12E1") -> "Unreal Engine PAK Package"
            else -> "Nhị phân / Dữ liệu (${header.size} bytes đọc được)"
        }
    }
}
