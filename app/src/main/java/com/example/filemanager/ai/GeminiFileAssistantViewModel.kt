package com.example.filemanager.ai

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.filemanager.model.FileItem
import com.example.filemanager.utils.FileUtils
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

private const val TAG = "GeminiFileAssistantVM"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_TEXT_SNIPPET_BYTES = 48 * 1024
private const val MAX_IMAGE_EDGE_PX = 1280

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

sealed interface GeminiUiState {
    data object Idle : GeminiUiState
    data object Loading : GeminiUiState
    data class Streaming(val text: String) : GeminiUiState
    data class Success(val text: String) : GeminiUiState
    data class Error(val message: String) : GeminiUiState
}

data class GeminiChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val attachmentName: String? = null
)

data class FolderInsightsResult(
    val directoryName: String,
    val summary: String,
    val cleanupTips: List<String>,
    val suggestedFolders: List<String>,
    val riskAlerts: List<String>
)

sealed interface FolderInsightsUiState {
    data object Idle : FolderInsightsUiState
    data object Loading : FolderInsightsUiState
    data class Streaming(val partialChars: Int) : FolderInsightsUiState
    data class Success(val insights: FolderInsightsResult) : FolderInsightsUiState
    data class Error(val message: String) : FolderInsightsUiState
}

internal object GeminiFailoverPolicy {
    fun isTransientAiFailure(e: Throwable): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            return isTransientServerMessage(e.message)
        }
        return false
    }

    fun isTransientServerMessage(rawMessage: String?): Boolean {
        val message = rawMessage.orEmpty().lowercase()
        if (message.isBlank()) return false
        if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
            return false
        }
        return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
            TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }

    fun formatUserFacingError(
        rawMessage: String?,
        providerMode: AppCheckProviderMode,
        diagnostic: AppCheckDiagnosticResult? = null
    ): String {
        val base = rawMessage?.takeIf { it.isNotBlank() }
            ?: "Không thể kết nối Gemini AI. Kiểm tra mạng hoặc cấu hình App Check."
        val isAppCheckRelated = "app check" in base.lowercase() ||
            "attestation" in base.lowercase() ||
            "recaptcha" in base.lowercase() ||
            (diagnostic != null && !diagnostic.isSuccess)
        if (!isAppCheckRelated) {
            return base
        }

        return buildString {
            appendLine(base)
            if (diagnostic?.errorDetail != null && diagnostic.errorDetail !in base) {
                appendLine()
                appendLine("Chi tiết App Check: ${diagnostic.errorDetail}")
            }
            appendLine()
            append("Mode: ${providerMode.name}")
            if (diagnostic != null) {
                append(" • APK SHA-1: ${diagnostic.apkSha1}")
                if (!diagnostic.sha1MatchesProject && diagnostic.apkSha1 != "Không xác định") {
                    append(" (KHÁC SHA-1 dự án: ${diagnostic.expectedSha1})")
                }
            }
            appendLine()
            append(
                "Nhấn biểu tượng Khiên bảo mật ở góc trên để kiểm tra chi tiết hoặc nhập Firebase App Check Debug Token cho máy này."
            )
        }
    }
}

class GeminiFileAssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val assistantSystemInstruction: Content by lazy {
        content {
            text(
                "Bạn là Trợ lý AI kỹ thuật tích hợp trong ứng dụng File Manager Pro trên Android. " +
                    "Hãy trả lời ngắn gọn, chính xác, hữu ích bằng tiếng Việt về quản lý tệp, phân tích mã nguồn, " +
                    "log, APK, cơ sở dữ liệu, hình ảnh và tối ưu dung lượng."
            )
        }
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = assistantSystemInstruction
        )

    private val primaryChatModel: GenerativeModel by lazy {
        // gemini-4-hydrogen rejects ThinkingLevel.MINIMAL with HTTP 400; use LOW for responsive UI latency.
        createChatModel(modelName = PRIMARY_MODEL_NAME, level = ThinkingLevel.LOW)
    }

    private val fallbackChatModel: GenerativeModel by lazy {
        createChatModel(modelName = FALLBACK_MODEL_NAME, level = ThinkingLevel.MINIMAL)
    }

    private val insightsSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Tóm tắt ngắn gọn cấu trúc thư mục và các loại tệp chính"),
                "cleanupTips" to Schema.array(
                    items = Schema.string(),
                    description = "Danh sách mẹo dọn dẹp hoặc tối ưu dung lượng cụ thể"
                ),
                "suggestedFolders" to Schema.array(
                    items = Schema.string(),
                    description = "Đề xuất nhóm thư mục sắp xếp gọn gàng"
                ),
                "riskAlerts" to Schema.array(
                    items = Schema.string(),
                    description = "Cảnh báo tệp nhạy cảm, tệp tạm lớn hoặc khả năng trùng lặp"
                )
            ),
            optionalProperties = listOf("riskAlerts")
        )
    }

    private fun insightsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = insightsSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryInsightsModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = insightsConfig(ThinkingLevel.LOW),
            systemInstruction = assistantSystemInstruction
        )
    }

    private val fallbackInsightsModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = insightsConfig(ThinkingLevel.MINIMAL),
            systemInstruction = assistantSystemInstruction
        )
    }

    private val conversationHistory = mutableListOf<Content>()
    private var nextMessageId = 1L

    private val _uiState = MutableStateFlow<GeminiUiState>(GeminiUiState.Idle)
    val uiState: StateFlow<GeminiUiState> = _uiState.asStateFlow()

    private val _messages = MutableStateFlow<List<GeminiChatMessage>>(emptyList())
    val messages: StateFlow<List<GeminiChatMessage>> = _messages.asStateFlow()

    private val _attachedFile = MutableStateFlow<File?>(null)
    val attachedFile: StateFlow<File?> = _attachedFile.asStateFlow()

    private val _folderInsightsState = MutableStateFlow<FolderInsightsUiState>(FolderInsightsUiState.Idle)
    val folderInsightsState: StateFlow<FolderInsightsUiState> = _folderInsightsState.asStateFlow()

    private val _appCheckDiagnostics = MutableStateFlow<AppCheckDiagnosticResult?>(null)
    val appCheckDiagnostics: StateFlow<AppCheckDiagnosticResult?> = _appCheckDiagnostics.asStateFlow()

    private val _isRunningAppCheckTest = MutableStateFlow(false)
    val isRunningAppCheckTest: StateFlow<Boolean> = _isRunningAppCheckTest.asStateFlow()

    fun refreshAppCheckDiagnostics(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _isRunningAppCheckTest.value = true
            _appCheckDiagnostics.value = runAppCheckSelfTest(getApplication(), forceRefresh = forceRefresh)
            _isRunningAppCheckTest.value = false
        }
    }

    fun applyManualDebugToken(token: String) {
        if (saveManualDebugToken(getApplication(), token)) {
            refreshAppCheckDiagnostics(forceRefresh = true)
        }
    }

    fun switchToRecaptchaProvider() {
        clearManualDebugTokenAndUseRecaptcha(getApplication())
        refreshAppCheckDiagnostics(forceRefresh = true)
    }

    fun attachFile(file: File?) {
        _attachedFile.value = file?.takeIf { it.exists() && it.isFile && it.canRead() }
    }

    fun clearConversation() {
        conversationHistory.clear()
        _messages.value = emptyList()
        _uiState.value = GeminiUiState.Idle
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!GeminiFailoverPolicy.isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun sendChatMessage(rawPrompt: String) {
        val trimmedPrompt = rawPrompt.trim()
        val file = _attachedFile.value
        if (trimmedPrompt.isBlank() && file == null) return

        val effectivePrompt = trimmedPrompt.ifBlank {
            "Hãy phân tích chi tiết tệp \"${file?.name.orEmpty()}\" và tóm tắt nội dung quan trọng."
        }

        val userMsg = GeminiChatMessage(
            id = nextMessageId++,
            isUser = true,
            text = effectivePrompt,
            attachmentName = file?.name
        )
        _messages.value = _messages.value + userMsg
        _uiState.value = GeminiUiState.Loading

        viewModelScope.launch {
            if (runCatching { FirebaseApp.getInstance() }.isFailure) {
                _uiState.value = GeminiUiState.Error(
                    "Bản APK hiện tại chưa được đóng gói tệp google-services.json nên chưa thể kết nối Firebase AI Logic."
                )
                return@launch
            }
            val appCheckDiag = runAppCheckSelfTest(getApplication(), forceRefresh = false)
            _appCheckDiagnostics.value = appCheckDiag
            if (!appCheckDiag.isSuccess) {
                _uiState.value = GeminiUiState.Error(
                    GeminiFailoverPolicy.formatUserFacingError(
                        rawMessage = appCheckDiag.errorDetail ?: "Không thể lấy Firebase App Check token.",
                        providerMode = appCheckDiag.providerMode,
                        diagnostic = appCheckDiag
                    )
                )
                return@launch
            }
            try {
                val requestContent = withContext(Dispatchers.IO) {
                    buildFileAwarePromptContent(effectivePrompt, file)
                }

                val historySnapshot = conversationHistory.toList()
                val replyText = runWithFallback(
                    primary = primaryChatModel,
                    fallback = fallbackChatModel
                ) { model ->
                    _uiState.value = GeminiUiState.Loading
                    val chat = model.startChat(history = historySnapshot)
                    val accumulated = StringBuilder()
                    chat.sendMessageStream(requestContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            accumulated.append(delta)
                            _uiState.value = GeminiUiState.Streaming(accumulated.toString())
                        }
                    }
                    accumulated.toString()
                }

                if (replyText.isNotBlank()) {
                    conversationHistory.add(content("user") { text(buildHistorySummary(effectivePrompt, file)) })
                    conversationHistory.add(content("model") { text(replyText) })
                    _messages.value = _messages.value + GeminiChatMessage(
                        id = nextMessageId++,
                        isUser = false,
                        text = replyText
                    )
                    _uiState.value = GeminiUiState.Success(replyText)
                } else {
                    _uiState.value = GeminiUiState.Error("Gemini không trả về nội dung phản hồi.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini chat timed out after fallback attempt", e)
                _uiState.value = GeminiUiState.Error("Yêu cầu Gemini đã hết thời gian chờ. Vui lòng thử lại.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini chat generation failed", e)
                val postDiag = if ("app check" in e.localizedMessage.orEmpty().lowercase()) {
                    runAppCheckSelfTest(getApplication(), forceRefresh = true).also {
                        _appCheckDiagnostics.value = it
                    }
                } else {
                    _appCheckDiagnostics.value
                }
                _uiState.value = GeminiUiState.Error(
                    GeminiFailoverPolicy.formatUserFacingError(
                        rawMessage = e.localizedMessage,
                        providerMode = activeAppCheckProviderMode,
                        diagnostic = postDiag
                    )
                )
            }
        }
    }

    fun analyzeDirectoryInsights(directory: File) {
        if (!directory.exists() || !directory.isDirectory) {
            _folderInsightsState.value = FolderInsightsUiState.Error("Thư mục không tồn tại hoặc không thể đọc.")
            return
        }

        _folderInsightsState.value = FolderInsightsUiState.Loading
        viewModelScope.launch {
            if (runCatching { FirebaseApp.getInstance() }.isFailure) {
                _folderInsightsState.value = FolderInsightsUiState.Error(
                    "Bản APK hiện tại chưa được đóng gói tệp google-services.json nên chưa thể kết nối Firebase AI Logic."
                )
                return@launch
            }
            val appCheckDiag = runAppCheckSelfTest(getApplication(), forceRefresh = false)
            _appCheckDiagnostics.value = appCheckDiag
            if (!appCheckDiag.isSuccess) {
                _folderInsightsState.value = FolderInsightsUiState.Error(
                    GeminiFailoverPolicy.formatUserFacingError(
                        rawMessage = appCheckDiag.errorDetail ?: "Không thể lấy Firebase App Check token.",
                        providerMode = appCheckDiag.providerMode,
                        diagnostic = appCheckDiag
                    )
                )
                return@launch
            }
            try {
                val metadataPrompt = withContext(Dispatchers.IO) {
                    buildDirectoryMetadataPrompt(directory)
                }

                val jsonString = runWithFallback(
                    primary = primaryInsightsModel,
                    fallback = fallbackInsightsModel
                ) { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(metadataPrompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                            _folderInsightsState.value = FolderInsightsUiState.Streaming(buffer.length)
                        }
                    }
                    buffer.toString()
                }

                if (jsonString.isBlank()) {
                    _folderInsightsState.value = FolderInsightsUiState.Error("Gemini trả về dữ liệu JSON trống.")
                    return@launch
                }

                val json = JSONObject(jsonString)
                val summary = json.optString("summary").ifBlank { "Đã hoàn tất phân tích thư mục ${directory.name}." }
                val cleanupArr = json.optJSONArray("cleanupTips")
                val cleanupTips = if (cleanupArr != null) {
                    (0 until cleanupArr.length()).mapNotNull { idx -> cleanupArr.optString(idx).takeIf { it.isNotBlank() } }
                } else emptyList()

                val folderArr = json.optJSONArray("suggestedFolders")
                val suggestedFolders = if (folderArr != null) {
                    (0 until folderArr.length()).mapNotNull { idx -> folderArr.optString(idx).takeIf { it.isNotBlank() } }
                } else emptyList()

                val riskArr = json.optJSONArray("riskAlerts")
                val riskAlerts = if (riskArr != null) {
                    (0 until riskArr.length()).mapNotNull { idx -> riskArr.optString(idx).takeIf { it.isNotBlank() } }
                } else emptyList()

                _folderInsightsState.value = FolderInsightsUiState.Success(
                    FolderInsightsResult(
                        directoryName = directory.name.ifBlank { directory.absolutePath },
                        summary = summary,
                        cleanupTips = cleanupTips,
                        suggestedFolders = suggestedFolders,
                        riskAlerts = riskAlerts
                    )
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Folder insights generation timed out after fallback", e)
                _folderInsightsState.value = FolderInsightsUiState.Error("Phân tích thư mục bị hết thời gian chờ. Vui lòng thử lại.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to generate or parse folder insights JSON", e)
                val postDiag = if ("app check" in e.localizedMessage.orEmpty().lowercase()) {
                    runAppCheckSelfTest(getApplication(), forceRefresh = true).also {
                        _appCheckDiagnostics.value = it
                    }
                } else {
                    _appCheckDiagnostics.value
                }
                _folderInsightsState.value = FolderInsightsUiState.Error(
                    GeminiFailoverPolicy.formatUserFacingError(
                        rawMessage = e.localizedMessage ?: "Không thể phân tích thư mục bằng Gemini AI.",
                        providerMode = activeAppCheckProviderMode,
                        diagnostic = postDiag
                    )
                )
            }
        }
    }

    private fun buildHistorySummary(prompt: String, file: File?): String {
        return if (file != null) "[Đính kèm: ${file.name}] $prompt" else prompt
    }

    private fun buildFileAwarePromptContent(prompt: String, file: File?): Content {
        if (file == null || !file.exists() || !file.isFile) {
            return content { text(prompt) }
        }

        val mime = FileUtils.getMimeType(file.name)
        val isImage = mime.startsWith("image/", ignoreCase = true) ||
            file.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "bmp")

        if (isImage) {
            val bitmap = decodeScaledBitmapUnderLimit(file)
            if (bitmap != null) {
                return content {
                    text("Tệp hình ảnh đính kèm: ${file.name} (${FileItem.formatBytes(file.length())})")
                    image(bitmap)
                    text(prompt)
                }
            }
        }

        val ext = file.extension.lowercase()
        val looksText = mime.startsWith("text/", ignoreCase = true) ||
            ext in setOf(
                "txt", "md", "json", "xml", "yml", "yaml", "kt", "kts", "java",
                "py", "js", "ts", "html", "css", "sql", "log", "properties",
                "gradle", "sh", "csv", "ini", "cfg", "toml"
            )

        val snippet = if (looksText && file.length() > 0L) {
            readBoundedUtf8Snippet(file)
        } else null

        val headerHex = FileUtils.readHeaderBytes(file, 16)
        val headerDesc = headerHex?.let {
            "${FileUtils.identifyHeaderMagic(it)} (${it.joinToString(" ") { b -> "%02X".format(b) }})"
        } ?: "Không xác định"

        val metadataBlock = buildString {
            appendLine("Thông tin tệp đính kèm:")
            appendLine("- Tên: ${file.name}")
            appendLine("- Đường dẫn: ${file.absolutePath}")
            appendLine("- Kích thước: ${FileItem.formatBytes(file.length())} (${file.length()} bytes)")
            appendLine("- Loại MIME: $mime")
            appendLine("- Chữ ký Header: $headerDesc")
            if (!snippet.isNullOrBlank()) {
                appendLine("\n--- Trích đoạn nội dung tệp ---")
                appendLine(snippet)
                appendLine("--- Hết trích đoạn ---")
            }
            appendLine("\nYêu cầu của người dùng: $prompt")
        }
        return content { text(metadataBlock) }
    }

    private fun decodeScaledBitmapUnderLimit(file: File): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sampleSize > MAX_IMAGE_EDGE_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun readBoundedUtf8Snippet(file: File): String {
        return try {
            file.inputStream().use { input ->
                val buf = ByteArray(MAX_TEXT_SNIPPET_BYTES)
                val read = input.read(buf)
                if (read <= 0) "" else String(buf, 0, read, StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildDirectoryMetadataPrompt(directory: File): String {
        val children = directory.listFiles()?.toList().orEmpty()
        val files = children.filter { it.isFile }
        val dirs = children.filter { it.isDirectory }
        val totalSize = files.sumOf { it.length() }
        val extCounts = files.groupBy { it.extension.lowercase().ifBlank { "(không đuôi)" } }
            .mapValues { it.value.size }
            .entries
            .sortedByDescending { it.value }
            .take(12)
            .joinToString(", ") { "${it.key}: ${it.value}" }

        val topFiles = files.sortedByDescending { it.length() }
            .take(15)
            .joinToString("\n") { "  • ${it.name} (${FileItem.formatBytes(it.length())})" }

        return buildString {
            appendLine("Phân tích cấu trúc thư mục sau và trả về JSON theo schema:")
            appendLine("Thư mục: ${directory.absolutePath}")
            appendLine("Số thư mục con: ${dirs.size}, Số tệp trực tiếp: ${files.size}, Tổng dung lượng tệp: ${FileItem.formatBytes(totalSize)}")
            appendLine("Phân bổ phần mở rộng: ${extCounts.ifBlank { "trống" }}")
            if (topFiles.isNotBlank()) {
                appendLine("Các tệp lớn nhất:")
                appendLine(topFiles)
            }
        }
    }
}
