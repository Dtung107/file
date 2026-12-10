package com.example.filemanager.extensions

import com.example.filemanager.extensions.network.CreateBlobRequestDto
import com.example.filemanager.extensions.network.CreateCommitRequestDto
import com.example.filemanager.extensions.network.CreateRepoRequestDto
import com.example.filemanager.extensions.network.CreateTreeRequestDto
import com.example.filemanager.extensions.network.GitHubApiService
import com.example.filemanager.extensions.network.GitHubApiServiceFactory
import com.example.filemanager.extensions.network.GitTreeEntryDto
import com.example.filemanager.extensions.network.PutFileContentRequestDto
import com.example.filemanager.extensions.network.UpdateRefRequestDto
import com.example.filemanager.extensions.network.WorkflowDispatchRequestDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import retrofit2.Response
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

data class SourceCodeEntry(
    val relativePath: String,
    val bytes: ByteArray,
    val executable: Boolean = false
)

data class GitHubRepositoryInfo(
    val owner: String,
    val name: String,
    val fullName: String,
    val htmlUrl: String,
    val defaultBranch: String,
    val createdFreshly: Boolean
)

data class GitPushSummary(
    val commitSha: String,
    val treeSha: String,
    val branch: String,
    val uploadedFilesCount: Int,
    val workflowFilePath: String?
)

data class WorkflowDispatchSummary(
    val workflowId: String,
    val dispatchedExplicitly: Boolean,
    val actionsUrl: String,
    val latestRunUrl: String?,
    val latestRunStatus: String?
)

sealed interface ServiceCallResult<out T> {
    data class Success<T>(val data: T) : ServiceCallResult<T>
    data class AuthExpired(val message: String) : ServiceCallResult<Nothing>
    data class HttpFailure(val code: Int, val message: String) : ServiceCallResult<Nothing>
    data class NetworkFailure(val message: String) : ServiceCallResult<Nothing>
}

/**
 * Service layer coordinating all GitHub REST endpoints:
 * 1. Verifying Personal Access Tokens
 * 2. Creating / retrieving repositories
 * 3. Pushing full source code trees
 * 4. Triggering GitHub Actions workflows to build Android APKs
 */
class GitHubIntegrationService(
    private val api: GitHubApiService
) {
    constructor(
        client: OkHttpClient = GitHubApiServiceFactory.defaultOkHttpClient(),
        baseUrl: String = GitHubApiServiceFactory.DEFAULT_BASE_URL
    ) : this(GitHubApiServiceFactory.create(client, baseUrl))

    suspend fun verifyPersonalAccessToken(rawToken: String): ServiceCallResult<Pair<GitHubUserProfile, String>> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        if (cleanToken.isBlank()) {
            return ServiceCallResult.AuthExpired("Mã GitHub Token trống hoặc không hợp lệ.")
        }
        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val response = api.getAuthenticatedUser("Bearer $cleanToken")
                if (response.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired(
                        "Mã GitHub Token không đúng hoặc đã hết hạn (401 Bad credentials)."
                    )
                }
                if (!response.isSuccessful) {
                    val apiMsg = parseGitHubError(response)
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        response.code(),
                        GitHubApkPushManager.redactToken(
                            "GitHub từ chối xác thực (HTTP ${response.code()}): $apiMsg",
                            cleanToken
                        )
                    )
                }
                val dto = response.body()
                if (dto == null || dto.login.isBlank()) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        response.code(),
                        "Không đọc được thông tin tài khoản GitHub."
                    )
                }
                val scopes = response.headers()["X-OAuth-Scopes"].orEmpty()
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                val profile = GitHubUserProfile(
                    login = dto.login,
                    name = dto.name?.takeIf { it.isNotBlank() && it != "null" } ?: dto.login,
                    avatarUrl = dto.avatarUrl?.takeIf { it != "null" }.orEmpty(),
                    scopes = scopes
                )
                ServiceCallResult.Success(profile to cleanToken)
            }
        }
    }

    suspend fun createOrGetRepository(
        rawToken: String,
        owner: String,
        repoName: String,
        isPrivate: Boolean = false,
        description: String = "Android project pushed by File Manager Pro for automated APK CI/CD"
    ): ServiceCallResult<GitHubRepositoryInfo> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        val cleanRepo = GitHubApkPushManager.sanitizeRepoName(repoName)
        if (cleanToken.isBlank()) {
            return ServiceCallResult.AuthExpired("Thiếu GitHub Token hợp lệ.")
        }
        if (cleanRepo.isBlank()) {
            return ServiceCallResult.HttpFailure(400, "Tên kho lưu trữ không hợp lệ.")
        }

        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val auth = "Bearer $cleanToken"
                val existing = api.getRepository(auth, owner, cleanRepo)
                if (existing.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (existing.isSuccessful) {
                    val body = existing.body()
                    val branch = body?.defaultBranch?.takeIf { it.isNotBlank() && it != "null" } ?: "main"
                    val fullName = body?.fullName?.takeIf { it.isNotBlank() } ?: "$owner/$cleanRepo"
                    val htmlUrl = body?.htmlUrl?.takeIf { it.isNotBlank() } ?: "https://github.com/$fullName"
                    return@safeApiCall ServiceCallResult.Success(
                        GitHubRepositoryInfo(
                            owner = owner,
                            name = cleanRepo,
                            fullName = fullName,
                            htmlUrl = htmlUrl,
                            defaultBranch = branch,
                            createdFreshly = false
                        )
                    )
                }
                if (existing.code() != 404) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        existing.code(),
                        "Không truy cập được repo (HTTP ${existing.code()}): ${parseGitHubError(existing)}"
                    )
                }

                // Auto-create repository when not found
                val created = api.createRepository(
                    authorization = auth,
                    request = CreateRepoRequestDto(
                        name = cleanRepo,
                        isPrivate = isPrivate,
                        autoInit = true,
                        description = description
                    )
                )
                if (created.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (!created.isSuccessful) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        created.code(),
                        "Không tạo được repo '$cleanRepo' (HTTP ${created.code()}): ${parseGitHubError(created)}"
                    )
                }
                val body = created.body()
                val branch = body?.defaultBranch?.takeIf { it.isNotBlank() && it != "null" } ?: "main"
                val fullName = body?.fullName?.takeIf { it.isNotBlank() } ?: "$owner/$cleanRepo"
                val htmlUrl = body?.htmlUrl?.takeIf { it.isNotBlank() } ?: "https://github.com/$fullName"
                ServiceCallResult.Success(
                    GitHubRepositoryInfo(
                        owner = owner,
                        name = cleanRepo,
                        fullName = fullName,
                        htmlUrl = htmlUrl,
                        defaultBranch = branch,
                        createdFreshly = true
                    )
                )
            }
        }
    }

    suspend fun pushCodeDirectory(
        rawToken: String,
        owner: String,
        repoName: String,
        branch: String,
        entries: List<SourceCodeEntry>,
        commitMessage: String = "🚀 Push full source & trigger APK build via File Manager Pro",
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ServiceCallResult<GitPushSummary> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        if (cleanToken.isBlank()) {
            return ServiceCallResult.AuthExpired("Thiếu GitHub Token hợp lệ.")
        }
        if (entries.isEmpty()) {
            return ServiceCallResult.HttpFailure(400, "Không có tệp mã nguồn nào để đẩy lên GitHub.")
        }

        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val auth = "Bearer $cleanToken"

                // 1. Ensure initial branch HEAD exists
                val parentSha = when (val headRes = ensureBranchHeadSha(auth, owner, repoName, branch)) {
                    is ServiceCallResult.Success -> headRes.data
                    is ServiceCallResult.AuthExpired -> return@safeApiCall headRes
                    is ServiceCallResult.HttpFailure -> return@safeApiCall headRes
                    is ServiceCallResult.NetworkFailure -> return@safeApiCall headRes
                }

                // 2. Prepare Git tree entries:
                // - Small valid UTF-8 text files are embedded inline in POST /git/trees (zero extra round-trips)
                // - Binary / large files upload concurrently with bounded parallelism (Semaphore)
                val inlineEntries = ArrayList<GitTreeEntryDto>()
                val binaryEntries = ArrayList<SourceCodeEntry>()
                var cumulativeInlineBytes = 0

                for (entry in entries) {
                    val inlineText = tryDecodeInlineUtf8Text(entry.bytes, cumulativeInlineBytes)
                    if (inlineText != null) {
                        cumulativeInlineBytes += entry.bytes.size
                        inlineEntries.add(
                            GitTreeEntryDto(
                                path = entry.relativePath,
                                mode = if (entry.executable) "100755" else "100644",
                                type = "blob",
                                sha = null,
                                content = inlineText
                            )
                        )
                    } else {
                        binaryEntries.add(entry)
                    }
                }

                onProgress(
                    0.35f,
                    "Đang đóng gói ${inlineEntries.size} tệp văn bản & ${binaryEntries.size} tệp nhị phân..."
                )

                val uploadedBinaryEntries = if (binaryEntries.isEmpty()) {
                    emptyList()
                } else {
                    val completedCounter = AtomicInteger(inlineEntries.size)
                    val semaphore = Semaphore(MAX_CONCURRENT_BLOB_UPLOADS)
                    val binaryResults = coroutineScope {
                        binaryEntries.map { entry ->
                            async {
                                semaphore.withPermit {
                                    val blobResp = api.createBlob(
                                        authorization = auth,
                                        owner = owner,
                                        repo = repoName,
                                        request = CreateBlobRequestDto(
                                            base64Content = Base64.getEncoder().encodeToString(entry.bytes),
                                            encoding = "base64"
                                        )
                                    )
                                    val done = completedCounter.incrementAndGet()
                                    val pct = 0.35f + (0.42f * done.toFloat() / entries.size.toFloat())
                                    onProgress(pct, "Đang đồng bộ ($done/${entries.size}): ${entry.relativePath}")

                                    when {
                                        blobResp.code() == 401 ->
                                            ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                                        !blobResp.isSuccessful ->
                                            ServiceCallResult.HttpFailure(
                                                blobResp.code(),
                                                "Lỗi tải tệp ${entry.relativePath} (HTTP ${blobResp.code()}): ${parseGitHubError(blobResp)}"
                                            )
                                        else -> {
                                            val blobSha = blobResp.body()?.sha.orEmpty()
                                            if (blobSha.isBlank()) {
                                                ServiceCallResult.HttpFailure(
                                                    500,
                                                    "GitHub không trả về SHA cho tệp ${entry.relativePath}."
                                                )
                                            } else {
                                                ServiceCallResult.Success(
                                                    GitTreeEntryDto(
                                                        path = entry.relativePath,
                                                        mode = if (entry.executable) "100755" else "100644",
                                                        type = "blob",
                                                        sha = blobSha,
                                                        content = null
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }

                    val collected = ArrayList<GitTreeEntryDto>(binaryResults.size)
                    for (res in binaryResults) {
                        when (res) {
                            is ServiceCallResult.Success -> collected.add(res.data)
                            is ServiceCallResult.AuthExpired -> return@safeApiCall res
                            is ServiceCallResult.HttpFailure -> return@safeApiCall res
                            is ServiceCallResult.NetworkFailure -> return@safeApiCall res
                        }
                    }
                    collected
                }

                val treeEntries = ArrayList<GitTreeEntryDto>(inlineEntries.size + uploadedBinaryEntries.size).apply {
                    addAll(inlineEntries)
                    addAll(uploadedBinaryEntries)
                }

                // 3. Create Git tree
                onProgress(0.80f, "Đang tạo cây mã nguồn Git...")
                val treeResp = api.createTree(
                    authorization = auth,
                    owner = owner,
                    repo = repoName,
                    request = CreateTreeRequestDto(tree = treeEntries, baseTree = null)
                )
                if (treeResp.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (!treeResp.isSuccessful) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        treeResp.code(),
                        "Lỗi tạo cây Git (HTTP ${treeResp.code()}): ${parseGitHubError(treeResp)}"
                    )
                }
                val treeSha = treeResp.body()?.sha.orEmpty()
                if (treeSha.isBlank()) {
                    return@safeApiCall ServiceCallResult.HttpFailure(500, "Không nhận được SHA của cây Git.")
                }

                // 4. Create Git commit
                onProgress(0.88f, "Đang tạo commit & đồng bộ mã nguồn...")
                val parents = if (parentSha.isNullOrBlank()) emptyList() else listOf(parentSha)
                val commitResp = api.createCommit(
                    authorization = auth,
                    owner = owner,
                    repo = repoName,
                    request = CreateCommitRequestDto(
                        message = commitMessage,
                        tree = treeSha,
                        parents = parents
                    )
                )
                if (commitResp.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (!commitResp.isSuccessful) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        commitResp.code(),
                        "Lỗi tạo commit (HTTP ${commitResp.code()}): ${parseGitHubError(commitResp)}"
                    )
                }
                val commitSha = commitResp.body()?.sha.orEmpty()
                if (commitSha.isBlank()) {
                    return@safeApiCall ServiceCallResult.HttpFailure(500, "Không nhận được SHA của commit.")
                }

                // 5. Update branch ref (automatically starts on: push GitHub Actions)
                onProgress(0.93f, "Đang cập nhật nhánh $branch...")
                val refResp = api.updateBranchRef(
                    authorization = auth,
                    owner = owner,
                    repo = repoName,
                    branch = branch,
                    request = UpdateRefRequestDto(sha = commitSha, force = true)
                )
                if (refResp.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (!refResp.isSuccessful) {
                    val hint = if (refResp.code() == 403 || refResp.code() == 404) {
                        " (Kiểm tra lại Token đã bật đủ quyền 'repo' và 'workflow')"
                    } else ""
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        refResp.code(),
                        "Lỗi đẩy nhánh $branch (HTTP ${refResp.code()}): ${parseGitHubError(refResp)}$hint"
                    )
                }

                val workflowPath = entries.firstOrNull {
                    it.relativePath.startsWith(".github/workflows/") &&
                        (it.relativePath.endsWith(".yml") || it.relativePath.endsWith(".yaml"))
                }?.relativePath

                ServiceCallResult.Success(
                    GitPushSummary(
                        commitSha = commitSha,
                        treeSha = treeSha,
                        branch = branch,
                        uploadedFilesCount = entries.size,
                        workflowFilePath = workflowPath
                    )
                )
            }
        }
    }

    /**
     * Triggers the GitHub Actions APK build workflow explicitly via workflow_dispatch
     * (`POST /repos/{owner}/{repo}/actions/workflows/{workflow_id}/dispatches`)
     * and inspects the latest run URL so the user can jump directly to the APK build progress.
     */
    suspend fun triggerApkWorkflowBuild(
        rawToken: String,
        owner: String,
        repoName: String,
        workflowFileName: String = DEFAULT_WORKFLOW_FILE,
        ref: String = "main",
        inputs: Map<String, String> = emptyMap()
    ): ServiceCallResult<WorkflowDispatchSummary> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        if (cleanToken.isBlank()) {
            return ServiceCallResult.AuthExpired("Thiếu GitHub Token hợp lệ.")
        }

        val workflowId = workflowFileName.substringAfterLast('/').ifBlank { DEFAULT_WORKFLOW_FILE }
        val actionsUrl = "https://github.com/$owner/$repoName/actions"

        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val auth = "Bearer $cleanToken"
                val dispatchResp = api.dispatchWorkflow(
                    authorization = auth,
                    owner = owner,
                    repo = repoName,
                    workflowId = workflowId,
                    request = WorkflowDispatchRequestDto(ref = ref, inputs = inputs)
                )

                if (dispatchResp.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }

                // GitHub returns 204 No Content on successful workflow_dispatch.
                // Note: Immediately after a brand new repo push, GitHub may take a moment to index the new
                // workflow file for dispatch (404/422), even though `on: push` already queued it cleanly.
                val dispatchedExplicitly = dispatchResp.isSuccessful
                if (!dispatchedExplicitly && dispatchResp.code() !in setOf(404, 422)) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        dispatchResp.code(),
                        "Không kích hoạt được workflow '$workflowId' (HTTP ${dispatchResp.code()}): ${parseGitHubError(dispatchResp)}"
                    )
                }

                val latestRun = try {
                    val runsResp = api.listWorkflowRuns(auth, owner, repoName, perPage = 3)
                    if (runsResp.isSuccessful) {
                        runsResp.body()?.workflowRuns?.firstOrNull()
                    } else null
                } catch (_: Exception) {
                    null
                }

                ServiceCallResult.Success(
                    WorkflowDispatchSummary(
                        workflowId = workflowId,
                        dispatchedExplicitly = dispatchedExplicitly,
                        actionsUrl = actionsUrl,
                        latestRunUrl = latestRun?.htmlUrl?.takeIf { it.isNotBlank() },
                        latestRunStatus = latestRun?.status
                    )
                )
            }
        }
    }

    private suspend fun ensureBranchHeadSha(
        authHeader: String,
        owner: String,
        repoName: String,
        branch: String
    ): ServiceCallResult<String?> {
        val refResp = api.getBranchRef(authHeader, owner, repoName, branch)
        if (refResp.code() == 401) {
            return ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
        }
        if (refResp.isSuccessful) {
            val sha = refResp.body()?.obj?.sha
            if (!sha.isNullOrBlank()) {
                return ServiceCallResult.Success(sha)
            }
        }

        // Fallback if repository has no initial commit yet: seed README.md via Contents API
        val readmeBytes = "# $repoName\nPushed via File Manager Pro\n".toByteArray(Charsets.UTF_8)
        val seedResp = api.putFileContent(
            authorization = authHeader,
            owner = owner,
            repo = repoName,
            path = "README.md",
            request = PutFileContentRequestDto(
                message = "Initialize repository for File Manager Pro APK CI/CD",
                base64Content = Base64.getEncoder().encodeToString(readmeBytes),
                branch = branch
            )
        )
        if (seedResp.code() == 401) {
            return ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
        }
        if (!seedResp.isSuccessful) {
            return ServiceCallResult.HttpFailure(
                seedResp.code(),
                "Không khởi tạo được commit gốc (HTTP ${seedResp.code()}): ${parseGitHubError(seedResp)}"
            )
        }
        return ServiceCallResult.Success(seedResp.body()?.commit?.sha)
    }

    suspend fun fetchLatestWorkflowRun(
        rawToken: String,
        owner: String,
        repoName: String
    ): ServiceCallResult<WorkflowRunSummary?> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        val cleanRepo = GitHubApkPushManager.sanitizeRepoName(repoName)
        if (owner.isBlank() || cleanRepo.isBlank()) {
            return ServiceCallResult.HttpFailure(400, "Thiếu thông tin chủ sở hữu hoặc tên Repo GitHub.")
        }
        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val auth = if (cleanToken.isNotBlank()) "Bearer $cleanToken" else ""
                val runsResp = api.listWorkflowRuns(auth, owner.trim(), cleanRepo, perPage = 3)
                if (runsResp.code() == 401) {
                    return@safeApiCall ServiceCallResult.AuthExpired("Mã Token không hợp lệ hoặc đã hết hạn (401).")
                }
                if (!runsResp.isSuccessful) {
                    return@safeApiCall ServiceCallResult.HttpFailure(
                        runsResp.code(),
                        "Không kiểm tra được bản dựng Actions (HTTP ${runsResp.code()}): ${parseGitHubError(runsResp)}"
                    )
                }
                val latest = runsResp.body()?.workflowRuns?.firstOrNull()
                ServiceCallResult.Success(
                    latest?.let {
                        WorkflowRunSummary(
                            id = it.id,
                            name = it.name ?: "Build Android APK",
                            status = it.status ?: "unknown",
                            conclusion = it.conclusion,
                            htmlUrl = it.htmlUrl
                        )
                    }
                )
            }
        }
    }

    suspend fun downloadRepositoryArchive(
        owner: String,
        repoName: String,
        destinationFile: java.io.File,
        branch: String = "",
        rawToken: String = "",
        baseUrl: String = GitHubApiServiceFactory.DEFAULT_BASE_URL,
        httpClient: OkHttpClient = GitHubApiServiceFactory.defaultOkHttpClient()
    ): ServiceCallResult<java.io.File> {
        val cleanToken = GitHubApkPushManager.sanitizeToken(rawToken)
        val cleanOwner = owner.trim()
        val cleanRepo = GitHubApkPushManager.sanitizeRepoName(repoName)
        if (cleanOwner.isBlank() || cleanRepo.isBlank()) {
            return ServiceCallResult.HttpFailure(400, "Vui lòng nhập đúng tên tài khoản và tên Repo GitHub.")
        }

        return withContext(Dispatchers.IO) {
            safeApiCall(cleanToken) {
                val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
                val refSegment = branch.trim().takeIf { it.isNotBlank() }?.let { "/$it" }.orEmpty()
                val archiveUrl = "${normalizedBase}repos/$cleanOwner/$cleanRepo/zipball$refSegment"

                val requestBuilder = okhttp3.Request.Builder()
                    .url(archiveUrl)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "FileManagerPro-Android/1.0")
                if (cleanToken.isNotBlank()) {
                    requestBuilder.header("Authorization", "Bearer $cleanToken")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (response.code == 401) {
                        return@safeApiCall ServiceCallResult.AuthExpired(
                            "Repo riêng tư hoặc Token không hợp lệ/hết hạn (401)."
                        )
                    }
                    if (response.code == 404) {
                        return@safeApiCall ServiceCallResult.HttpFailure(
                            404,
                            "Không tìm thấy Repo '$cleanOwner/$cleanRepo' (hoặc repo riêng tư cần nhập GitHub Token)."
                        )
                    }
                    if (!response.isSuccessful) {
                        return@safeApiCall ServiceCallResult.HttpFailure(
                            response.code,
                            "Không tải được mã nguồn từ GitHub (HTTP ${response.code})."
                        )
                    }

                    val body = response.body ?: return@safeApiCall ServiceCallResult.HttpFailure(
                        500,
                        "Phản hồi tải mã nguồn từ GitHub bị trống."
                    )

                    destinationFile.parentFile?.mkdirs()
                    val tempFile = java.io.File(destinationFile.parentFile, "${destinationFile.name}.part")
                    body.byteStream().use { input ->
                        java.io.FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (!tempFile.exists() || tempFile.length() == 0L) {
                        tempFile.delete()
                        return@safeApiCall ServiceCallResult.HttpFailure(500, "Tệp tải về bị trống.")
                    }
                    if (destinationFile.exists()) {
                        destinationFile.delete()
                    }
                    if (!tempFile.renameTo(destinationFile)) {
                        tempFile.copyTo(destinationFile, overwrite = true)
                        tempFile.delete()
                    }
                    ServiceCallResult.Success(destinationFile)
                }
            }
        }
    }

    private inline fun <T> safeApiCall(
        cleanToken: String,
        block: () -> ServiceCallResult<T>
    ): ServiceCallResult<T> {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ServiceCallResult.NetworkFailure(
                GitHubApkPushManager.redactToken(
                    "Lỗi kết nối GitHub API: ${e.localizedMessage ?: "Vui lòng kiểm tra mạng"}",
                    cleanToken
                )
            )
        }
    }

    private fun parseGitHubError(response: Response<*>): String {
        val raw = try {
            response.errorBody()?.string().orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (raw.isBlank()) return "Không có phản hồi chi tiết"
        return try {
            JSONObject(raw).optString("message").takeIf { it.isNotBlank() } ?: raw.take(180)
        } catch (_: Exception) {
            raw.take(180)
        }
    }

    private fun tryDecodeInlineUtf8Text(bytes: ByteArray, cumulativeBytes: Int): String? {
        if (bytes.size > MAX_INLINE_TEXT_BYTES) return null
        if (cumulativeBytes + bytes.size > MAX_TOTAL_INLINE_BYTES) return null
        if (bytes.isEmpty()) return ""
        for (b in bytes) {
            if (b == 0.toByte()) return null
        }
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val DEFAULT_WORKFLOW_FILE = "android.yml"
        private const val MAX_INLINE_TEXT_BYTES = 256 * 1024
        private const val MAX_TOTAL_INLINE_BYTES = 4 * 1024 * 1024
        private const val MAX_CONCURRENT_BLOB_UPLOADS = 6
    }
}

data class WorkflowRunSummary(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String
)
