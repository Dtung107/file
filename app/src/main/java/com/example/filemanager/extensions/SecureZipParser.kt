package com.example.filemanager.extensions

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

class InvalidZipSignatureException(message: String) : SecurityException(message)

class ZipSlipSecurityException(message: String) : SecurityException(message)

/**
 * High-speed, hardened ZIP source parser executed prior to GitHub Git Data API push:
 * 1. Verifies valid PKZIP Local File Header magic bytes (`50 4B 03 04`)
 * 2. Enforces strict Zip Slip protection against traversal (`../`), absolute paths, drive letters, and null bytes
 * 3. Filters out heavy/unnecessary directories (`node_modules/`, `.git/`, `dist/`, `build/`, etc.) BEFORE streaming bytes
 */
object SecureZipParser {

    val ZIP_MAGIC_BYTES = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    val IGNORED_DIRECTORIES: Set<String> = setOf(
        "node_modules",
        ".git",
        "dist",
        "build",
        ".gradle",
        ".idea",
        ".cxx",
        "__pycache__",
        ".dart_tool",
        "__MACOSX",
        ".kotlin",
        ".aistudio",
        ".build-outputs"
    )

    private val WINDOWS_DRIVE_PREFIX = Regex("^[A-Za-z]:.*")
    private val VIRTUAL_SANDBOX_ROOT = File("/zip_sandbox").canonicalFile

    fun verifyMagicBytes(zipFile: File) {
        if (!zipFile.exists() || !zipFile.isFile || !zipFile.canRead()) {
            throw InvalidZipSignatureException("Không thể đọc tệp nén .zip: ${zipFile.name}")
        }
        if (zipFile.length() < ZIP_MAGIC_BYTES.size) {
            throw InvalidZipSignatureException("Tệp '${zipFile.name}' quá nhỏ, không phải định dạng ZIP hợp lệ (thiếu chữ ký 50 4B 03 04).")
        }
        val header = ByteArray(4)
        FileInputStream(zipFile).use { fis ->
            val read = fis.read(header)
            if (read < 4 || !header.contentEquals(ZIP_MAGIC_BYTES)) {
                throw InvalidZipSignatureException(
                    "Tệp '${zipFile.name}' không có chữ ký ZIP hợp lệ (50 4B 03 04). Vui lòng kiểm tra lại tệp .zip."
                )
            }
        }
    }

    /**
     * Validates a raw ZIP entry path against Zip Slip attacks before any directory filtering or extraction.
     * Rejects null bytes, leading slashes, Windows drive prefixes, `..` traversal segments, and
     * canonical escape outside a virtual sandbox root.
     */
    fun validateZipEntryPath(rawEntryName: String): String {
        if (rawEntryName.indexOf('\u0000') >= 0) {
            throw ZipSlipSecurityException("Phát hiện ký tự null bất thường trong đường dẫn ZIP.")
        }
        val slashNormalized = rawEntryName.replace('\\', '/')
        if (slashNormalized.startsWith("/") || WINDOWS_DRIVE_PREFIX.matches(slashNormalized)) {
            throw ZipSlipSecurityException("Phát hiện đường dẫn tuyệt đối nguy hiểm (Zip Slip): $rawEntryName")
        }

        val rawSegments = slashNormalized.split('/')
        for (segment in rawSegments) {
            if (segment == "..") {
                throw ZipSlipSecurityException("Phát hiện đường dẫn vượt cấp trái phép '../' (Zip Slip): $rawEntryName")
            }
        }

        val cleanSegments = rawSegments.filter { it.isNotBlank() && it != "." }
        if (cleanSegments.isEmpty()) return ""

        val relativeClean = cleanSegments.joinToString("/")
        val sandboxTarget = File(VIRTUAL_SANDBOX_ROOT, relativeClean).canonicalFile
        val rootPathWithSep = VIRTUAL_SANDBOX_ROOT.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        if (sandboxTarget.path != VIRTUAL_SANDBOX_ROOT.path && !sandboxTarget.path.startsWith(rootPathWithSep)) {
            throw ZipSlipSecurityException("Đường dẫn ZIP vượt ngoài phạm vi thư mục gốc: $rawEntryName")
        }

        return relativeClean
    }

    fun shouldIgnoreRelativePath(cleanRelativePath: String): Boolean {
        if (cleanRelativePath.isBlank()) return true
        val segments = cleanRelativePath.split('/')
        return segments.any { it in IGNORED_DIRECTORIES }
    }

    fun parseArchiveEntries(
        zipFile: File,
        maxEntries: Int = 800,
        maxEntrySizeBytes: Long = 8L * 1024L * 1024L
    ): List<SourceCodeEntry> {
        verifyMagicBytes(zipFile)

        val parsedEntries = mutableListOf<SourceCodeEntry>()
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            val buffer = ByteArray(16 * 1024)
            var entry = zis.nextEntry
            while (entry != null) {
                // Always inspect path for Zip Slip even for directory entries or ignored folders
                val safeRelativePath = validateZipEntryPath(entry.name)

                if (!entry.isDirectory && safeRelativePath.isNotBlank() && !shouldIgnoreRelativePath(safeRelativePath)) {
                    if (parsedEntries.size < maxEntries) {
                        val out = ByteArrayOutputStream()
                        var total = 0L
                        var exceeded = false
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxEntrySizeBytes) {
                                exceeded = true
                                break
                            }
                            out.write(buffer, 0, read)
                        }
                        if (!exceeded) {
                            val fileName = safeRelativePath.substringAfterLast('/')
                            val isExec = fileName == "gradlew" || fileName.endsWith(".sh", ignoreCase = true)
                            parsedEntries.add(
                                SourceCodeEntry(
                                    relativePath = safeRelativePath,
                                    bytes = out.toByteArray(),
                                    executable = isExec
                                )
                            )
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Unwrap redundant single top-level directory (e.g. "my-project-main/app/..." -> "app/...")
        if (parsedEntries.isNotEmpty()) {
            val topSegments = parsedEntries.mapNotNull { entry ->
                entry.relativePath.substringBefore('/', missingDelimiterValue = "").takeIf { it.isNotBlank() }
            }
            if (topSegments.size == parsedEntries.size) {
                val commonRoot = topSegments.first()
                if (commonRoot != ".github" && topSegments.all { it == commonRoot }) {
                    val prefix = "$commonRoot/"
                    return parsedEntries.map { it.copy(relativePath = it.relativePath.removePrefix(prefix)) }
                }
            }
        }

        return parsedEntries
    }
}
