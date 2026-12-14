package com.example

import com.example.filemanager.extensions.GitHubIntegrationService
import com.example.filemanager.extensions.ServiceCallResult
import com.example.filemanager.ui.source.SourcePackageHelper
import com.example.filemanager.ui.source.SourcePackageOrigin
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SourcePackageAndGitHubDownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun inspectZipFileReadsValidArchiveAndRejectsCorruptFile() {
        val validZip = tempFolder.newFile("valid-source.zip")
        ZipOutputStream(validZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("app/src/main/java/MainActivity.kt"))
            zos.write("class MainActivity".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(".github/workflows/android.yml"))
            zos.write("name: Build".toByteArray())
            zos.closeEntry()
        }

        val summary = SourcePackageHelper.inspectZipFile(validZip, SourcePackageOrigin.DEVICE_DOWNLOADS)
        assertTrue(summary.isReady)
        assertEquals(2, summary.totalFiles)
        assertEquals(SourcePackageOrigin.DEVICE_DOWNLOADS, summary.origin)
        assertEquals(".github/workflows/android.yml", summary.highlightedFiles.first().path)

        val invalidFile = tempFolder.newFile("corrupt.zip").apply {
            writeText("not-a-zip")
        }
        val badSummary = SourcePackageHelper.inspectZipFile(invalidFile)
        assertFalse(badSummary.isReady)
        assertEquals(0, badSummary.totalFiles)
    }

    @Test
    fun downloadRepositoryArchiveWritesZipAndHandles401Or404() = runBlocking {
        val payloadBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("repo-main/build.gradle.kts"))
                zos.write("plugins {}".toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/repos/octo/good-repo/zipball") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(payloadBytes.toResponseBody("application/zip".toMediaType()))
                            .build()
                    }
                    path.endsWith("/repos/octo/private-repo/zipball") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(401)
                            .message("Unauthorized")
                            .body("{\"message\":\"Bad credentials\"}".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body("{\"message\":\"Not Found\"}".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
            })
            .build()

        val service = GitHubIntegrationService(client = client, baseUrl = "https://mock.github.local/")
        val destFile = File(tempFolder.root, "downloaded/FileManagerPro-Source-Updated.zip")

        val okRes = service.downloadRepositoryArchive(
            owner = "octo",
            repoName = "good-repo",
            destinationFile = destFile,
            baseUrl = "https://mock.github.local/",
            httpClient = client
        )
        assertTrue(okRes is ServiceCallResult.Success)
        val savedSummary = SourcePackageHelper.inspectZipFile(destFile, SourcePackageOrigin.GITHUB_DOWNLOAD)
        assertTrue(savedSummary.isReady)
        assertEquals(1, savedSummary.totalFiles)

        val authErr = service.downloadRepositoryArchive(
            owner = "octo",
            repoName = "private-repo",
            destinationFile = destFile,
            baseUrl = "https://mock.github.local/",
            httpClient = client
        )
        assertTrue(authErr is ServiceCallResult.AuthExpired)

        val notFound = service.downloadRepositoryArchive(
            owner = "octo",
            repoName = "missing-repo",
            destinationFile = destFile,
            baseUrl = "https://mock.github.local/",
            httpClient = client
        )
        assertTrue(notFound is ServiceCallResult.HttpFailure)
        assertEquals(404, (notFound as ServiceCallResult.HttpFailure).code)
    }
}
