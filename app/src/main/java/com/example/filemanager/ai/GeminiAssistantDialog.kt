package com.example.filemanager.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.filemanager.model.FileItem
import com.example.filemanager.ui.extensions.openExternalUrl
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
fun GeminiHomeFeatureCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    ElectricBlue.copy(alpha = 0.65f),
                    CyanGlow.copy(alpha = 0.55f),
                    VioletGlow.copy(alpha = 0.55f)
                )
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        ElectricBlue.copy(alpha = 0.14f),
                        ObsidianCardTop,
                        ObsidianCardBottom
                    )
                )
            )
            .clickable(onClick = onClick)
            .testTag("home_gemini_ai_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ElectricBlue.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Trợ lý AI Gemini",
                        tint = CyanGlow,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Trợ lý AI Gemini",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = CyanGlow.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "GEMINI AI",
                            color = CyanGlow,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Phân tích tệp, hình ảnh, mã nguồn & gợi ý sắp xếp thư mục",
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = CyanGlow,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun GeminiAssistantDialog(
    currentDirectory: File,
    initialFile: File? = null,
    onDismiss: () -> Unit,
    aiViewModel: GeminiFileAssistantViewModel = viewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val uiState by aiViewModel.uiState.collectAsState()
    val messages by aiViewModel.messages.collectAsState()
    val attachedFile by aiViewModel.attachedFile.collectAsState()
    val insightsState by aiViewModel.folderInsightsState.collectAsState()
    val appCheckDiag by aiViewModel.appCheckDiagnostics.collectAsState()
    val isTestingAppCheck by aiViewModel.isRunningAppCheckTest.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var promptInput by remember { mutableStateOf("") }
    var isImportingFile by remember { mutableStateOf(false) }
    var showAppCheckPanel by remember { mutableStateOf(false) }
    var manualDebugTokenInput by remember { mutableStateOf(getSavedManualDebugToken(context)) }

    LaunchedEffect(initialFile) {
        if (initialFile != null) {
            aiViewModel.attachFile(initialFile)
            selectedTab = 0
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                isImportingFile = true
                val copied = withContext(Dispatchers.IO) { copyUriToAiCache(context, uri) }
                if (copied != null) aiViewModel.attachFile(copied)
                isImportingFile = false
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                isImportingFile = true
                val copied = withContext(Dispatchers.IO) { copyUriToAiCache(context, uri) }
                if (copied != null) aiViewModel.attachFile(copied)
                isImportingFile = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianDeep,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .imePadding()
                .testTag("gemini_assistant_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    ElectricBlue.copy(alpha = 0.16f),
                                    VioletGlow.copy(alpha = 0.14f),
                                    ObsidianCardBottom
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CyanGlow.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = CyanGlow,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Trợ lý AI Gemini",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Firebase AI Logic • Phân tích tệp & thư mục",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(
                        onClick = {
                            showAppCheckPanel = !showAppCheckPanel
                            if (showAppCheckPanel && appCheckDiag == null) {
                                aiViewModel.refreshAppCheckDiagnostics(forceRefresh = false)
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gemini_appcheck_diag_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Kiểm tra & Cấu hình App Check",
                            tint = if (appCheckDiag?.isSuccess == false) ColorErrorRed else CyanGlow
                        )
                    }
                    if (messages.isNotEmpty() && selectedTab == 0) {
                        IconButton(
                            onClick = { aiViewModel.clearConversation() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Xoá lịch sử chat",
                                tint = TextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gemini_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng Trợ lý AI",
                            tint = TextSecondary
                        )
                    }
                }

                if (showAppCheckPanel) {
                    AppCheckDiagnosticsCard(
                        diagnostic = appCheckDiag,
                        isRunning = isTestingAppCheck,
                        manualTokenInput = manualDebugTokenInput,
                        onManualTokenChange = { manualDebugTokenInput = it },
                        onGenerateUuid = { manualDebugTokenInput = generateOrReadLocalDebugUuid(context) },
                        onSaveManualToken = { aiViewModel.applyManualDebugToken(manualDebugTokenInput) },
                        onSwitchToRecaptcha = {
                            manualDebugTokenInput = ""
                            aiViewModel.switchToRecaptchaProvider()
                        },
                        onRunTest = { aiViewModel.refreshAppCheckDiagnostics(forceRefresh = true) },
                        onClose = { showAppCheckPanel = false },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                } else {
                    // Mode tabs
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = CharcoalSurface,
                    contentColor = CyanGlow
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Hỏi đáp & Phân tích tệp", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Gợi ý thư mục (JSON)", fontSize = 12.sp) }
                    )
                }

                if (selectedTab == 0) {
                    // Chat & File Analysis View
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Attachment + Quick Prompts
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { documentPicker.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("gemini_attach_file_button")
                            ) {
                                Icon(Icons.Default.AttachFile, null, tint = CyanGlow, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Đính kèm tệp", color = TextPrimary, fontSize = 11.5.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    imagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, VioletGlow.copy(alpha = 0.5f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("gemini_attach_image_button")
                            ) {
                                Icon(Icons.Default.Image, null, tint = VioletGlow, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Phân tích ảnh", color = TextPrimary, fontSize = 11.5.sp)
                            }
                        }

                        if (isImportingFile) {
                            LinearProgressIndicator(
                                color = CyanGlow,
                                trackColor = CharcoalSurfaceHighlight,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        attachedFile?.let { file ->
                            Surface(
                                color = ElectricBlue.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Description, null, tint = CyanGlow, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = FileItem.formatBytes(file.length()),
                                            color = TextSecondary,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = { aiViewModel.attachFile(null) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Close, "Bỏ đính kèm", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        val quickPrompts = remember(attachedFile) {
                            if (attachedFile != null) {
                                listOf(
                                    "Tóm tắt nội dung chính",
                                    "Kiểm tra lỗi / rủi ro bảo mật",
                                    "Giải thích cấu trúc tệp này"
                                )
                            } else {
                                listOf(
                                    "Cách dọn bộ nhớ Android an toàn?",
                                    "Phân biệt thư mục Android/data và obb",
                                    "Cách kiểm tra chữ ký APK SHA-256"
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickPrompts.forEach { preset ->
                                AssistChip(
                                    onClick = {
                                        promptInput = preset
                                        aiViewModel.sendChatMessage(preset)
                                        promptInput = ""
                                    },
                                    label = { Text(preset, color = TextPrimary, fontSize = 11.sp) },
                                    border = BorderStroke(0.8.dp, CyanGlow.copy(alpha = 0.35f)),
                                    colors = AssistChipDefaults.assistChipColors(containerColor = CharcoalSurface)
                                )
                            }
                        }

                        // Message Stream
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (messages.isEmpty() && uiState is GeminiUiState.Idle) {
                                item {
                                    Surface(
                                        color = CharcoalSurface,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "Xin chào! Tôi là Trợ lý AI Gemini trong File Manager Pro.",
                                                color = CyanGlow,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                            Text(
                                                text = "Bạn có thể đính kèm tệp văn bản, log, mã nguồn, ảnh chụp màn hình hoặc đặt câu hỏi trực tiếp bên dưới.",
                                                color = TextSecondary,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }

                            items(messages, key = { it.id }) { msg ->
                                Surface(
                                    color = if (msg.isUser) ElectricBlue.copy(alpha = 0.22f) else CharcoalSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (msg.isUser) ElectricBlue.copy(alpha = 0.45f) else CharcoalSurfaceHighlight
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (msg.isUser) "Bạn" else "Gemini AI",
                                            color = if (msg.isUser) CyanGlow else VioletGlow,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                        msg.attachmentName?.let { att ->
                                            Text(
                                                text = "📎 $att",
                                                color = GoldAccent,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Text(
                                            text = msg.text,
                                            color = TextPrimary,
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp
                                        )
                                    }
                                }
                            }

                            when (val st = uiState) {
                                is GeminiUiState.Loading -> {
                                    item {
                                        Surface(
                                            color = CharcoalSurface,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.3f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = CyanGlow
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Text("Gemini đang suy nghĩ...", color = TextSecondary, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }

                                is GeminiUiState.Streaming -> {
                                    item {
                                        Surface(
                                            color = CharcoalSurface,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(11.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "Gemini AI (đang trả lời...)",
                                                    color = CyanGlow,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp
                                                )
                                                Text(
                                                    text = st.text,
                                                    color = TextPrimary,
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                is GeminiUiState.Error -> {
                                    item {
                                        Surface(
                                            color = ColorErrorRed.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, ColorErrorRed.copy(alpha = 0.5f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(11.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text("Lỗi Gemini AI", color = ColorErrorRed, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                                Text(st.message, color = TextPrimary, fontSize = 12.sp)
                                                if ("app check" in st.message.lowercase() || "recaptcha" in st.message.lowercase()) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            showAppCheckPanel = true
                                                            aiViewModel.refreshAppCheckDiagnostics(forceRefresh = true)
                                                        },
                                                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.6f)),
                                                        shape = RoundedCornerShape(8.dp),
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                        modifier = Modifier.heightIn(min = 48.dp)
                                                    ) {
                                                        Icon(Icons.Default.Security, null, tint = CyanGlow, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Mở chẩn đoán App Check", color = CyanGlow, fontSize = 11.5.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                else -> Unit
                            }
                        }

                        // Prompt Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .imePadding(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = promptInput,
                                onValueChange = { promptInput = it },
                                placeholder = { Text("Hỏi Gemini về tệp hoặc bộ nhớ...", color = TextMuted, fontSize = 12.sp) },
                                maxLines = 3,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = CharcoalBackground,
                                    unfocusedContainerColor = CharcoalBackground,
                                    focusedBorderColor = CyanGlow,
                                    unfocusedBorderColor = CharcoalSurfaceHighlight,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gemini_prompt_input")
                            )
                            val isBusy = uiState is GeminiUiState.Loading || uiState is GeminiUiState.Streaming
                            FilledIconButton(
                                onClick = {
                                    val textToSend = promptInput
                                    promptInput = ""
                                    aiViewModel.sendChatMessage(textToSend)
                                },
                                enabled = !isBusy && (promptInput.isNotBlank() || attachedFile != null),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = ElectricBlue,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("gemini_send_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi tới Gemini")
                            }
                        }
                    }
                } else {
                    // Structured JSON Folder Insights Tab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = CharcoalSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CharcoalSurfaceHighlight),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Thư mục đang mở: ${currentDirectory.name.ifBlank { currentDirectory.absolutePath }}",
                                    color = CyanGlow,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = currentDirectory.absolutePath,
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                                Button(
                                    onClick = { aiViewModel.analyzeDirectoryInsights(currentDirectory) },
                                    enabled = insightsState !is FolderInsightsUiState.Loading &&
                                        insightsState !is FolderInsightsUiState.Streaming,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("gemini_analyze_folder_button")
                                ) {
                                    Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Phân tích & Đề xuất sắp xếp bằng Gemini", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                        }

                        when (val st = insightsState) {
                            is FolderInsightsUiState.Idle -> {
                                Text(
                                    text = "Nhấn nút trên để Gemini quét siêu dữ liệu thư mục và trả về báo cáo JSON có cấu trúc.",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            is FolderInsightsUiState.Loading,
                            is FolderInsightsUiState.Streaming -> {
                                Surface(
                                    color = CharcoalSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = CyanGlow, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = if (st is FolderInsightsUiState.Streaming) {
                                                "Đang nhận luồng JSON từ Gemini (${st.partialChars} ký tự)..."
                                            } else {
                                                "Đang gửi thống kê thư mục tới Gemini..."
                                            },
                                            color = TextPrimary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            is FolderInsightsUiState.Error -> {
                                Surface(
                                    color = ColorErrorRed.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, ColorErrorRed.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = st.message,
                                            color = TextPrimary,
                                            fontSize = 12.sp
                                        )
                                        if ("app check" in st.message.lowercase() || "recaptcha" in st.message.lowercase()) {
                                            OutlinedButton(
                                                onClick = {
                                                    showAppCheckPanel = true
                                                    aiViewModel.refreshAppCheckDiagnostics(forceRefresh = true)
                                                },
                                                border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.6f)),
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Icon(Icons.Default.Security, null, tint = CyanGlow, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Mở chẩn đoán App Check", color = CyanGlow, fontSize = 11.5.sp)
                                            }
                                        }
                                    }
                                }
                            }

                            is FolderInsightsUiState.Success -> {
                                val data = st.insights
                                InsightsSectionCard(
                                    title = "Tóm tắt cấu trúc",
                                    accentColor = CyanGlow,
                                    lines = listOf(data.summary)
                                )
                                if (data.suggestedFolders.isNotEmpty()) {
                                    InsightsSectionCard(
                                        title = "Đề xuất nhóm thư mục",
                                        accentColor = VioletGlow,
                                        lines = data.suggestedFolders.map { "• $it" }
                                    )
                                }
                                if (data.cleanupTips.isNotEmpty()) {
                                    InsightsSectionCard(
                                        title = "Gợi ý dọn dẹp & Tối ưu",
                                        accentColor = GoldAccent,
                                        lines = data.cleanupTips.map { "• $it" }
                                    )
                                }
                                if (data.riskAlerts.isNotEmpty()) {
                                    InsightsSectionCard(
                                        title = "Lưu ý & Cảnh báo",
                                        accentColor = ColorErrorRed,
                                        lines = data.riskAlerts.map { "• $it" }
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun AppCheckDiagnosticsCard(
    diagnostic: AppCheckDiagnosticResult?,
    isRunning: Boolean,
    manualTokenInput: String,
    onManualTokenChange: (String) -> Unit,
    onGenerateUuid: () -> Unit,
    onSaveManualToken: () -> Unit,
    onSwitchToRecaptcha: () -> Unit,
    onRunTest: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (manualTokenInput.isBlank()) {
            onGenerateUuid()
        }
    }

    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f)),
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("gemini_appcheck_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Security, null, tint = CyanGlow, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Chẩn đoán & Cấu hình App Check",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Quay lại chat", color = CyanGlow, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            val modeName = (diagnostic?.providerMode ?: activeAppCheckProviderMode).name
            val sha1 = diagnostic?.apkSha1 ?: getApkSigningSha1(context)
            Text(
                text = "Provider hiện tại: $modeName\nAPK SHA-1: $sha1",
                color = TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            if (diagnostic != null) {
                val ok = diagnostic.isSuccess
                Text(
                    text = if (ok) {
                        "Trạng thái: Hợp lệ (Token ${diagnostic.tokenLength} ký tự) — Bạn có thể bấm Quay lại chat để hỏi Gemini!"
                    } else {
                        "Lỗi gốc: ${diagnostic.errorDetail ?: "Không xác định"}"
                    },
                    color = if (ok) ColorSuccessGreen else ColorErrorRed,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp
                )
            }

            HorizontalDivider(color = CharcoalSurfaceHighlight)

            Text(
                text = "Nếu reCAPTCHA Enterprise báo 403 trên máy cài APK ngoài Play Store:\n1) Chép mã UUID bên dưới\n2) Mở Firebase App Check → chọn File Manager Pro → Manage debug tokens → Add debug token và dán UUID\n3) Quay lại nhấn Áp dụng Token.",
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            OutlinedTextField(
                value = manualTokenInput,
                onValueChange = {
                    copiedNotice = false
                    onManualTokenChange(it)
                },
                singleLine = true,
                label = { Text("Mã UUID Debug Token", fontSize = 11.sp) },
                placeholder = { Text("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx", fontSize = 11.sp, color = TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CharcoalBackground,
                    unfocusedContainerColor = CharcoalBackground,
                    focusedBorderColor = CyanGlow,
                    unfocusedBorderColor = CharcoalSurfaceHighlight,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gemini_debug_token_input")
            )

            if (copiedNotice) {
                Text(
                    text = "Đã chép mã UUID vào khay nhớ tạm!",
                    color = ColorSuccessGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        copiedNotice = false
                        onGenerateUuid()
                    },
                    border = BorderStroke(1.dp, VioletGlow.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Tạo UUID", fontSize = 11.sp, color = VioletGlow)
                }
                OutlinedButton(
                    onClick = {
                        if (manualTokenInput.isNotBlank()) {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(manualTokenInput.trim()))
                            copiedNotice = true
                        }
                    },
                    enabled = manualTokenInput.isNotBlank(),
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Chép", fontSize = 11.sp, color = GoldAccent)
                }
                Button(
                    onClick = onSaveManualToken,
                    enabled = manualTokenInput.isNotBlank() && !isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = VioletGlow),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("gemini_save_debug_token_button")
                ) {
                    Text("Áp dụng Token", fontSize = 11.sp, color = Color.White)
                }
            }

            OutlinedButton(
                onClick = {
                    openExternalUrl(
                        context,
                        "https://console.firebase.google.com/project/gen-lang-client-0857043015/appcheck/apps"
                    )
                },
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Mở Firebase App Check Console", fontSize = 11.5.sp, color = GoldAccent)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRunTest,
                    enabled = !isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (isRunning) "Đang kiểm tra..." else "Kiểm tra App Check",
                        fontSize = 11.5.sp,
                        color = Color.White
                    )
                }
                OutlinedButton(
                    onClick = onSwitchToRecaptcha,
                    enabled = !isRunning,
                    border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Dùng reCAPTCHA", fontSize = 11.sp, color = CyanGlow)
                }
            }
        }
    }
}

@Composable
private fun InsightsSectionCard(
    title: String,
    accentColor: Color,
    lines: List<String>
) {
    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, color = accentColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            lines.forEach { line ->
                Text(line, color = TextPrimary, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

private fun copyUriToAiCache(context: Context, uri: Uri): File? {
    return try {
        var displayName = "ai_attachment_${System.currentTimeMillis()}"
        if ("content".equals(uri.scheme, ignoreCase = true)) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                }
            }
        }
        val cleanName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.cacheDir, "gemini_attachments").apply { mkdirs() }
        val target = File(dir, cleanName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
            }
        }
        target.takeIf { it.exists() && it.length() > 0L }
    } catch (_: Exception) {
        null
    }
}
