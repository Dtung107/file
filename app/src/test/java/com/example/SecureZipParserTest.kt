package com.example

import com.example.filemanager.extensions.InvalidZipSignatureException
import com.example.filemanager.extensions.SecureZipParser
import com.example.filemanager.extensions.ZipSlipSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SecureZipParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test(expected = InvalidZipSignatureException::class)
    fun verifyMagicBytes_rejectsNonZipFile() {
        val fakeZip = tempFolder.newFile("fake.zip")
        fakeZip.writeBytes("NOT_A_VALID_ZIP_FILE".toByteArray(Charsets.UTF_8))

        SecureZipParser.parseArchiveEntries(fakeZip)
    }

    @Test(expected = InvalidZipSignatureException::class)
    fun verifyMagicBytes_rejectsTooShortFile() {
        val tiny = tempFolder.newFile("tiny.zip")
        tiny.writeBytes(byteArrayOf(0x50, 0x4B))

        SecureZipParser.verifyMagicBytes(tiny)
    }

    @Test
    fun validateZipEntryPath_blocksTraversalAbsoluteAndNullBytes() {
        val maliciousPaths = listOf(
            "../evil.sh",
            "app/../../etc/passwd",
            "/etc/shadow",
            "\\Windows\\System32\\cmd.exe",
            "C:\\Users\\evil.exe",
            "node_modules/../../escape.txt",
            "good\u0000.txt"
        )
        for (bad in maliciousPaths) {
            var threw = false
            try {
                SecureZipParser.validateZipEntryPath(bad)
            } catch (_: ZipSlipSecurityException) {
                threw = true
            }
            assertTrue("Expected ZipSlipSecurityException for path: $bad", threw)
        }
    }

    @Test(expected = ZipSlipSecurityException::class)
    fun parseArchiveEntries_abortsOnZipSlipEntryInsideArchive() {
        val zipFile = tempFolder.newFile("zip-slip.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("app/Main.kt"))
            zos.write("fun main() {}".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("../../outside_target.txt"))
            zos.write("malicious".toByteArray())
            zos.closeEntry()
        }

        SecureZipParser.parseArchiveEntries(zipFile)
    }

    @Test
    fun parseArchiveEntries_filtersHeavyDirectoriesAndUnwrapsSingleRoot() {
        val zipFile = tempFolder.newFile("clean-project.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun add(path: String, text: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("MyProject-main/package.json", """{"name":"demo"}""")
            add("MyProject-main/src/App.kt", "class App")
            add("MyProject-main/node_modules/lodash/index.js", "heavy")
            add("MyProject-main/dist/bundle.js", "compiled")
            add("MyProject-main/build/outputs/app.apk", "binary")
            add("MyProject-main/.git/objects/abc", "git")
            add("MyProject-main/.gradle/cache/data", "gradle")
            add("__MACOSX/._MyProject-main", "apple")
        }

        val entries = SecureZipParser.parseArchiveEntries(zipFile)
        val paths = entries.map { it.relativePath }

        assertEquals(listOf("package.json", "src/App.kt"), paths)
        assertFalse(paths.any { it.contains("node_modules") || it.contains("dist") || it.contains("build") || it.contains(".git") })
    }
}
