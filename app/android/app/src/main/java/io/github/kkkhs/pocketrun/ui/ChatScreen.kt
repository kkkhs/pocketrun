package io.github.kkkhs.pocketrun.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.PocketRunAccessibilityService
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.VoiceInputSession
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ChatScreen(
    runtime: PocketRunRuntime,
    activity: Activity?,
    prefillPrompt: String?,
    onPrefillConsumed: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenModelSwitcher: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onLaunchQuickPopup: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val chatRuntime by runtime.agent.chatRuntime.collectAsState()
    val conversations by runtime.agent.conversations.collectAsState()
    val activeConversation by runtime.agent.activeConversation.collectAsState()
    val modelConfig by runtime.agent.modelConfig.collectAsState()
    val modelProfiles by runtime.agent.modelProfiles.collectAsState()
    val approvalMode by runtime.agent.approvalMode.collectAsState()
    val memory by runtime.agent.memory.collectAsState()
    val workspaceFiles by runtime.agent.workspaceFiles.collectAsState()
    val scheduledTasks by runtime.agent.scheduledTasks.collectAsState()
    val inboxItems by runtime.agent.inboxItems.collectAsState()
    val readiness by runtime.agent.readiness.collectAsState()
    val accessibilityState by runtime.agent.accessibilityState.collectAsState()
    val liveScreenState by runtime.liveScreen.state.collectAsState()
    val developerMode by runtime.agent.developerMode.collectAsState()
    val speakingItemId by runtime.agent.speakingItemId.collectAsState()
    val enabledScheduledCount = remember(scheduledTasks) { scheduledTasks.count { it.enabled } }
    val unreadInboxCount = remember(inboxItems) { inboxItems.count { it.status == InboxItemStatus.UNREAD } }
    val pendingInboxCount = remember(inboxItems) { inboxItems.count { it.status != InboxItemStatus.DONE } }

    var draft by remember { mutableStateOf("") }
    var drawerQuery by remember { mutableStateOf("") }
    var pendingDeleteConv by remember { mutableStateOf<ChatConversation?>(null) }
    var clipboardSuggestion by remember { mutableStateOf<ClipboardSuggestion?>(null) }
    var includeMemory by remember { mutableStateOf(true) }
    var attachedImage by remember { mutableStateOf<ChatImageAttachment?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var voiceListening by remember { mutableStateOf(false) }
    var voicePartial by remember { mutableStateOf("") }
    var voiceBaseDraft by remember { mutableStateOf("") }
    var showToolsSheet by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    val expandedTraces = remember { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()
    var autoFollowBottom by remember(activeConversation?.id) { mutableStateOf(true) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { runtime.agent.importImageAttachment(uri) }
                .onSuccess {
                    attachedImage = it
                    sendError = null
                }
                .onFailure { sendError = it.message ?: "无法导入所选图片。" }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (!captured || uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { runtime.agent.importImageAttachment(uri) }
                .onSuccess {
                    attachedImage = it
                    sendError = null
                }
                .onFailure { sendError = it.message ?: "拍照图片处理失败。" }
        }
    }

    fun appendVoiceTranscript(transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        draft = if (voiceBaseDraft.isBlank()) clean else "${voiceBaseDraft.trimEnd()} $clean"
    }

    val voiceSession = remember(context) {
        VoiceInputSession(
            context = context,
            onListeningChanged = { listening ->
                voiceListening = listening
                if (!listening) voicePartial = ""
            },
            onPartialText = { partial ->
                voicePartial = partial
                appendVoiceTranscript(partial)
            },
            onFinalText = { finalText ->
                voicePartial = ""
                appendVoiceTranscript(finalText)
            },
            onError = { err ->
                voicePartial = ""
                toastMessage = err
            },
        )
    }
    DisposableEffect(voiceSession) {
        onDispose { voiceSession.destroy() }
    }

    val speechIntentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (text.isNotEmpty()) {
            appendVoiceTranscript(text)
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            voiceSession.start()
        } else {
            toastMessage = "需要麦克风权限才能使用语音输入"
        }
    }

    fun launchGalleryPick() {
        dismissKeyboard()
        runCatching {
            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.onFailure {
            sendError = "无法打开系统相册：${it.message}"
        }
    }

    fun launchCameraCapture() {
        dismissKeyboard()
        runCatching {
            val (_, uri) = runtime.agent.createCameraCaptureFileAndUri()
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            sendError = "无法调用系统相机：${it.message}"
        }
    }

    fun toggleVoiceInput() {
        if (voiceListening) {
            voiceSession.stop()
            return
        }
        dismissKeyboard()
        voiceBaseDraft = draft
        voicePartial = ""
        when {
            VoiceInputSession.isDirectRecognitionAvailable(context) -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    voiceSession.start()
                } else {
                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            VoiceInputSession.hasRecognizerActivity(context) -> {
                runCatching {
                    speechIntentLauncher.launch(VoiceInputSession.buildRecognizerIntent(partial = false))
                }.onFailure {
                    toastMessage = "当前设备无法打开系统语音识别"
                }
            }
            else -> {
                toastMessage = "当前设备未启用语音服务，可用键盘语音输入"
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    delay(260)
                    clipboardSuggestion = runtime.agent.peekClipboardSuggestion()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        delay(320)
        clipboardSuggestion = runtime.agent.peekClipboardSuggestion()
    }

    val isAtBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = layout.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= total - 1 &&
                (lastVisible.offset + lastVisible.size) <= (layout.viewportEndOffset + 72)
        }
    }

    val chatScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    // Dragging down (available.y > 0) scrolls chat upward toward earlier content:
                    // immediately pause auto-follow so streaming never fights the user's thumb!
                    if (available.y > 4f) {
                        autoFollowBottom = false
                    }
                    if (abs(available.y) > 8f) {
                        dismissKeyboard()
                    }
                }
                return Offset.Zero
            }
        }
    }

    suspend fun scrollToBottom(smooth: Boolean) {
        val total = listState.layoutInfo.totalItemsCount
        if (total <= 0) return
        val lastIndex = total - 1
        val layout = listState.layoutInfo
        val lastVisible = layout.visibleItemsInfo.lastOrNull()
        if (lastVisible != null && lastVisible.index == lastIndex) {
            val overflow = (lastVisible.offset + lastVisible.size) - layout.viewportEndOffset
            if (overflow > 0) {
                if (smooth) listState.animateScrollBy(overflow.toFloat())
                else listState.scrollBy(overflow.toFloat())
            }
        } else {
            if (smooth) listState.animateScrollToItem(lastIndex) else listState.scrollToItem(lastIndex)
            val after = listState.layoutInfo.visibleItemsInfo.lastOrNull()
            if (after != null) {
                val overflow = (after.offset + after.size) - listState.layoutInfo.viewportEndOffset
                if (overflow > 0) listState.scrollBy(overflow.toFloat())
            }
        }
    }

    LaunchedEffect(isAtBottom, listState.isScrollInProgress) {
        if (!listState.isScrollInProgress && isAtBottom) {
            autoFollowBottom = true
        }
    }

    LaunchedEffect(prefillPrompt) {
        if (!prefillPrompt.isNullOrBlank()) {
            draft = prefillPrompt
            onPrefillConsumed()
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(1800)
            toastMessage = null
        }
    }

    val isActiveTurn = chatRuntime.phase in setOf(
        ChatPhase.STREAMING,
        ChatPhase.WAITING_APPROVAL,
        ChatPhase.TOOL_EXECUTING,
    )

    LaunchedEffect(isActiveTurn, chatRuntime.taskId) {
        if (!isActiveTurn) {
            elapsedSec = 0
            return@LaunchedEffect
        }
        val started = System.currentTimeMillis()
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - started) / 1000L).toInt()
            delay(1000)
        }
    }

    LaunchedEffect(chatRuntime.pendingApproval?.requestNonce) {
        if (chatRuntime.pendingApproval != null) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val messages = activeConversation?.messages.orEmpty()
    val runtimeBelongsToActive = chatRuntime.conversationId == null ||
        chatRuntime.conversationId == activeConversation?.id
    val isCurrentConversationActive = isActiveTurn && runtimeBelongsToActive
    val hasOtherActiveConversation = isActiveTurn && !runtimeBelongsToActive && !chatRuntime.conversationId.isNullOrBlank()
    val showWelcome = messages.isEmpty() && !isCurrentConversationActive

    LaunchedEffect(
        activeConversation?.id,
        messages.size,
        chatRuntime.streamingText.length,
        chatRuntime.activeTools.size,
        chatRuntime.pendingApproval?.requestNonce,
    ) {
        if (showWelcome || !autoFollowBottom || listState.isScrollInProgress) return@LaunchedEffect
        runCatching { scrollToBottom(smooth = false) }
    }

    fun sendPrompt(rawText: String, imageOverride: ChatImageAttachment? = attachedImage) {
        val clean = rawText.trim()
        if ((clean.isEmpty() && imageOverride == null) || isActiveTurn) return
        if (voiceListening) voiceSession.stop()
        dismissKeyboard()
        val imageToSend = imageOverride
        draft = ""
        attachedImage = null
        sendError = null
        autoFollowBottom = true
        scope.launch {
            runCatching {
                runtime.agent.sendChatMessage(clean, includeMemory, activity, imageToSend)
            }.onFailure {
                sendError = it.message ?: "发送失败，请检查模型配置。"
                draft = clean
                attachedImage = imageToSend
            }
        }
    }

    val activeProfileLabel = remember(modelProfiles, modelConfig, developerMode) {
        val full = modelProfiles.firstOrNull { it.active }?.name?.ifBlank { null }
            ?: friendlyModelLabel(modelConfig.model)
        if (developerMode) full else consumerHeaderLabel(modelConfig.model, full)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = colors.surface,
                modifier = Modifier.width(304.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        PocketRunBrandMark(size = 34.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("PocketRun", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("你的随身 AI 助手", color = colors.muted, fontSize = 11.5.sp)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accentSoft)
                            .clickable {
                                scope.launch {
                                    runtime.agent.createNewConversation()
                                    drawerState.close()
                                }
                            }
                            .padding(vertical = 11.dp),
                    ) {
                        NewChatIcon(colors.accent, 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("新建对话", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(Modifier.height(14.dp))
                    // Live keyword search across encrypted conversations & briefings
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceAlt)
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                    ) {
                        SearchIcon(colors.muted, 14.dp)
                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.weight(1f)) {
                            if (drawerQuery.isEmpty()) {
                                Text("搜索历史对话与简报…", color = colors.muted, fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = drawerQuery,
                                onValueChange = { drawerQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.text, fontSize = 13.5.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (drawerQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { drawerQuery = "" }
                                    .padding(2.dp),
                            ) {
                                CloseIcon(colors.muted, 11.dp)
                            }
                        }
                    }

                    val filteredConvs = remember(conversations, drawerQuery) {
                        val q = drawerQuery.trim().lowercase()
                        if (q.isEmpty()) {
                            conversations
                        } else {
                            conversations.filter { c ->
                                c.title.lowercase().contains(q) ||
                                    c.messages.any { it.text.lowercase().contains(q) }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (drawerQuery.isBlank()) "历史对话 (${conversations.size})" else "匹配结果 (${filteredConvs.size})",
                        color = colors.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    Spacer(Modifier.height(6.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (filteredConvs.isEmpty()) {
                            Text(
                                text = if (drawerQuery.isBlank()) "暂无历史会话" else "未找到包含「${drawerQuery.trim()}」的对话",
                                color = colors.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            )
                        } else {
                            filteredConvs.forEach { conv ->
                                val selected = activeConversation?.id == conv.id
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) colors.surfaceAlt else Color.Transparent)
                                        .clickable {
                                            scope.launch {
                                                runtime.agent.selectConversation(conv.id)
                                                drawerState.close()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = conv.title.ifBlank { "新对话" },
                                        color = if (selected) colors.accent else colors.text,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { pendingDeleteConv = conv }
                                            .padding(4.dp),
                                    ) {
                                        TrashIcon(colors.muted, 13.dp)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.hairline, thickness = 0.8.dp)
                    Spacer(Modifier.height(8.dp))
                    DrawerMenuItem(
                        label = when {
                            unreadInboxCount > 0 -> "今日动态与任务 ($unreadInboxCount 未读)"
                            pendingInboxCount > 0 -> "今日动态与任务 ($pendingInboxCount 待处理)"
                            enabledScheduledCount > 0 -> "今日动态与任务 ($enabledScheduledCount 定时)"
                            else -> "今日动态与任务中心"
                        },
                        icon = { InboxIcon(if (unreadInboxCount > 0 || enabledScheduledCount > 0) colors.accent else colors.textSecondary, 16.dp) },
                        colors = colors,
                        onClick = {
                            dismissKeyboard()
                            scope.launch { drawerState.close() }
                            onOpenTasks()
                        },
                    )
                    DrawerMenuItem(
                        label = "我的文件 (${workspaceFiles.size})",
                        icon = { FolderIcon(colors.textSecondary, 16.dp) },
                        colors = colors,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenFiles()
                        },
                    )
                    DrawerMenuItem(
                        label = when {
                            liveScreenState.active -> "实时看屏控机（运行中）"
                            accessibilityState.connected -> "实时看屏控机（已就绪）"
                            else -> "实时看屏控机（免配对）"
                        },
                        icon = {
                            PhoneScreenIcon(
                                if (liveScreenState.active || accessibilityState.connected) colors.accent else colors.textSecondary,
                                16.dp,
                            )
                        },
                        colors = colors,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenLiveScreen()
                        },
                    )
                    DrawerMenuItem(
                        label = "设置与模型",
                        icon = { SettingsGearIcon(colors.textSecondary, 16.dp) },
                        colors = colors,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenSettings()
                        },
                    )
                    DrawerMenuItem(
                        label = "悬浮快捷窗（随时唤醒）",
                        icon = { GridAppsIcon(colors.textSecondary, 16.dp) },
                        colors = colors,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onLaunchQuickPopup()
                        },
                    )
                    if (developerMode) {
                        DrawerMenuItem(
                            label = "原生内核诊断",
                            icon = { ShieldIcon(colors.textSecondary, 16.dp) },
                            colors = colors,
                            onClick = {
                                scope.launch { drawerState.close() }
                                onOpenDiagnostics()
                            },
                        )
                    }
                }
            }
        },
    ) {
        val bgModifier = if (showWelcome) {
            Modifier.background(
                Brush.verticalGradient(
                    0.0f to colors.welcomeMistTop,
                    0.62f to colors.welcomeMistTop,
                    1.0f to colors.welcomeMistBottom,
                ),
            )
        } else {
            Modifier.background(colors.background)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(bgModifier),
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding(),
        ) {
            // Mainstream 3-anchor clean top bar (Left: Drawer, Center: Model selector, Right: New Chat)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    TopCircleButton(
                        colors = colors,
                        contentDescription = "打开侧边栏",
                        onClick = {
                            dismissKeyboard()
                            scope.launch { drawerState.open() }
                        },
                    ) {
                        MenuIcon(colors.text, 17.dp)
                    }
                    if (unreadInboxCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 7.dp, end = 7.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(colors.accent),
                        )
                    }
                }

                // Centered model pill — exact ChatGPT / Claude / Gemini header standard
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 220.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .clickable {
                            dismissKeyboard()
                            onOpenModelSwitcher()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = activeProfileLabel,
                        color = colors.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChevronIcon(colors.muted, "down", 13.dp)
                }

                TopCircleButton(
                    colors = colors,
                    contentDescription = "新建对话",
                    onClick = {
                        dismissKeyboard()
                        scope.launch { runtime.agent.createNewConversation() }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    NewChatIcon(colors.text, 16.dp)
                }
            }

            if (hasOtherActiveConversation) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                        .clickable {
                            chatRuntime.conversationId?.let { id ->
                                scope.launch { runCatching { runtime.agent.selectConversation(id) } }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(colors.accent))
                    Text(
                        text = if (chatRuntime.phase == ChatPhase.WAITING_APPROVAL) {
                            "另一段对话正在等待你的确认"
                        } else {
                            "另一段对话正在后台执行任务"
                        },
                        color = colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text("返回查看 ›", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }

            // Main content area: Welcome empty state OR editorial conversation stream with jump-to-bottom FAB
            if (showWelcome) {
                WelcomeStage(
                    colors = colors,
                    unreadInboxCount = unreadInboxCount,
                    pendingInboxCount = pendingInboxCount,
                    enabledScheduledCount = enabledScheduledCount,
                    onOpenInbox = {
                        dismissKeyboard()
                        onOpenTasks()
                    },
                    onPickImage = ::launchGalleryPick,
                    onPickPrompt = { sendPrompt(it) },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = 14.dp,
                            bottom = 52.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(chatScrollConnection),
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            if (msg.role == "user") {
                                val userPhotoBmp = remember(msg.imagePath) {
                                    msg.imagePath?.let { path ->
                                        runCatching {
                                            val f = File(path)
                                            if (f.exists()) BitmapFactory.decodeFile(path) else null
                                        }.getOrNull()
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (userPhotoBmp != null) {
                                        Image(
                                            bitmap = userPhotoBmp.asImageBitmap(),
                                            contentDescription = "已发送的图片",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .widthIn(max = 220.dp)
                                                .heightIn(max = 260.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(colors.surfaceAlt)
                                                .border(0.8.dp, colors.border, RoundedCornerShape(18.dp)),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 290.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(colors.userBubble)
                                            .padding(horizontal = 16.dp, vertical = 11.dp),
                                    ) {
                                        Text(
                                            text = msg.text,
                                            color = colors.text,
                                            fontSize = 15.5.sp,
                                            lineHeight = 23.sp,
                                        )
                                    }
                                }
                            } else {
                                val lastAssistantId = messages.lastOrNull { it.role != "user" }?.id
                                val isLatestAssistant = msg.id == lastAssistantId && !isActiveTurn
                                val prevUserMsg = remember(messages, msg.id) {
                                    val idx = messages.indexOfFirst { it.id == msg.id }
                                    if (idx > 0) messages.subList(0, idx).lastOrNull { it.role == "user" } else null
                                }
                                AssistantMessageBlock(
                                    message = msg,
                                    expanded = expandedTraces[msg.id] == true,
                                    isSpeaking = speakingItemId == msg.id,
                                    canRegenerate = isLatestAssistant && prevUserMsg != null &&
                                        (prevUserMsg.text.isNotBlank() || !prevUserMsg.imagePath.isNullOrBlank()),
                                    onToggleTraces = { expandedTraces[msg.id] = !(expandedTraces[msg.id] == true) },
                                    onToggleSpeak = {
                                        runtime.agent.toggleSpeak(msg.id, msg.text) { err ->
                                            toastMessage = err
                                        }
                                    },
                                    onCopy = { content ->
                                        runtime.agent.copyToClipboard(content)
                                        toastMessage = "已复制到剪贴板"
                                    },
                                    onShare = { content ->
                                        runtime.agent.shareText(activity, content)
                                    },
                                    onPinInbox = {
                                        scope.launch {
                                            runCatching {
                                                runtime.agent.pinMessageToInbox(
                                                    title = activeConversation?.title.orEmpty(),
                                                    content = msg.text,
                                                    conversationId = activeConversation?.id,
                                                )
                                            }.onSuccess { toastMessage = "已收藏到「今日动态」" }
                                        }
                                    },
                                    onRegenerate = {
                                        prevUserMsg?.let { prev ->
                                            val restored = prev.imagePath?.let(runtime.agent::loadImageAttachment)
                                            sendPrompt(prev.text, imageOverride = restored)
                                        }
                                    },
                                    onOpenMemory = onOpenMemory,
                                    onOpenArtifact = onOpenArtifact,
                                )
                            }
                        }

                        // Active streaming / tool execution / approval block (scoped strictly to current conversation)
                        if (runtimeBelongsToActive &&
                            (isActiveTurn || chatRuntime.phase == ChatPhase.BUDGET_EXHAUSTED || chatRuntime.phase == ChatPhase.FAILED)
                        ) {
                            val lastUserMsg = messages.lastOrNull { it.role == "user" }
                            item(key = "live-runtime") {
                                LiveRuntimeBlock(
                                    runtimeState = chatRuntime,
                                    isActiveTurn = isActiveTurn,
                                    elapsedSec = elapsedSec,
                                    displayId = readiness.displayId,
                                    onApprove = { nonce ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            runCatching { runtime.agent.decideApproval(nonce, true) }
                                                .onFailure { sendError = it.message }
                                        }
                                    },
                                    onReject = { nonce ->
                                        scope.launch {
                                            runCatching { runtime.agent.decideApproval(nonce, false) }
                                                .onFailure { sendError = it.message }
                                        }
                                    },
                                    onContinue = { sendPrompt("请基于当前进度继续完成剩余步骤。") },
                                    onRetry = lastUserMsg?.let { prev ->
                                        {
                                            val restored = prev.imagePath?.let(runtime.agent::loadImageAttachment)
                                            sendPrompt(prev.text, imageOverride = restored)
                                        }
                                    },
                                    onSwitchModel = {
                                        dismissKeyboard()
                                        onOpenModelSwitcher()
                                    },
                                    onOpenVirtualDisplay = onOpenVirtualDisplay,
                                    onCopyCode = { content ->
                                        runtime.agent.copyToClipboard(content)
                                        toastMessage = "已复制到剪贴板"
                                    },
                                )
                            }
                        }
                    }

                    // 1-Tap Jump-to-Bottom floating button whenever scrolled up away from bottom
                    val showJumpBottom = !isAtBottom
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showJumpBottom,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.85f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                    ) {
                        val streamingPaused = isActiveTurn && !autoFollowBottom
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .shadow(6.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x22000000))
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.cardElevated)
                                .border(1.dp, colors.border, RoundedCornerShape(99.dp))
                                .clickable {
                                    dismissKeyboard()
                                    autoFollowBottom = true
                                    scope.launch { runCatching { scrollToBottom(smooth = true) } }
                                }
                                .padding(
                                    horizontal = if (streamingPaused) 13.dp else 10.dp,
                                    vertical = 8.dp,
                                ),
                        ) {
                            if (streamingPaused) {
                                Box(
                                    modifier = Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                )
                            }
                            ArrowDownIcon(if (streamingPaused) colors.accent else colors.text, 15.dp)
                            if (streamingPaused) {
                                Text(
                                    text = "回到底部 · 生成中",
                                    color = colors.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Live Voice Listening Indicator Banner
            if (voiceListening) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.dangerSoft)
                        .border(1.dp, colors.danger.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.danger),
                    )
                    Text(
                        text = if (voicePartial.isBlank()) "正在聆听，请说话…" else voicePartial,
                        color = colors.danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "完成",
                        color = colors.danger,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surface)
                            .clickable { voiceSession.stop() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Smart 1-tap Clipboard Action Chip (only when idle, empty draft, no attached photo, and external clipboard text/URL detected)
            val clipTip = clipboardSuggestion
            if (!isActiveTurn && !voiceListening && draft.isEmpty() && attachedImage == null && clipTip != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                        .clickable {
                            runtime.agent.dismissClipboardSuggestion(clipTip.hash)
                            clipboardSuggestion = null
                            sendPrompt(clipTip.prompt)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    if (clipTip.isUrl) {
                        GlobeIcon(colors.accent, 14.dp)
                    } else {
                        CopyIcon(colors.accent, 14.dp)
                    }
                    Text(
                        text = clipTip.label,
                        color = colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                runtime.agent.dismissClipboardSuggestion(clipTip.hash)
                                clipboardSuggestion = null
                            }
                            .padding(3.dp),
                    ) {
                        CloseIcon(colors.accent.copy(alpha = 0.7f), 11.dp)
                    }
                }
            }

            if (sendError != null) {
                Text(
                    text = sendError!!,
                    color = colors.danger,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            // Unified Gemini / ChatGPT / DeepSeek 2-row floating composer card with crisp sculpted border
            val displayReady = readiness.displayReady && (readiness.displayId ?: 0) > 0
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 12.dp, top = 4.dp)
                    .shadow(
                        elevation = if (colors.dark) 4.dp else 8.dp,
                        shape = RoundedCornerShape(26.dp),
                        ambientColor = Color(0x18000000),
                        spotColor = Color(0x14000000),
                    )
                    .clip(RoundedCornerShape(26.dp))
                    .background(colors.cardElevated)
                    .border(1.dp, colors.border, RoundedCornerShape(26.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                // Attached photo preview strip inside composer
                val currentPhoto = attachedImage
                if (currentPhoto != null) {
                    val thumbBmp = remember(currentPhoto.localPath) {
                        runCatching { BitmapFactory.decodeFile(currentPhoto.localPath) }.getOrNull()
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceAlt)
                            .padding(8.dp),
                    ) {
                        if (thumbBmp != null) {
                            Image(
                                bitmap = thumbBmp.asImageBitmap(),
                                contentDescription = "待发送图片预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已附加图片",
                                color = colors.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${currentPhoto.width}×${currentPhoto.height} · ${formatByteSize(currentPhoto.bytes.toLong())}",
                                color = colors.muted,
                                fontSize = 11.5.sp,
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(colors.surface)
                                .clickable { attachedImage = null },
                        ) {
                            CloseIcon(colors.muted, 11.dp)
                        }
                    }
                }

                // Row 1: Clean full-width input field
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    if (draft.isEmpty()) {
                        Text(
                            text = when {
                                attachedImage != null -> "问问关于这张图的问题，或直接发送…"
                                showWelcome -> "问我任何事，或发张图片让我看看…"
                                else -> "继续追问或下达新任务…"
                            },
                            color = colors.muted,
                            fontSize = 15.5.sp,
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        maxLines = 5,
                        textStyle = TextStyle(
                            color = colors.text,
                            fontSize = 15.5.sp,
                            lineHeight = 22.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Row 2: Integrated action toolbar inside the composer
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // '+' Tools & Attachments trigger (Gallery, Camera, Tasks, Files, Memory, Quick Popup)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .semantics { contentDescription = "更多工具" }
                            .clip(CircleShape)
                            .background(colors.surfaceAlt)
                            .clickable {
                                dismissKeyboard()
                                showToolsSheet = true
                            },
                    ) {
                        PlusIcon(colors.textSecondary, 17.dp)
                    }

                    // 1-tap Photo Picker shortcut right beside '+'
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .semantics { contentDescription = "选择图片" }
                            .clip(CircleShape)
                            .background(if (attachedImage != null) colors.accentSoft else colors.surfaceAlt)
                            .clickable { launchGalleryPick() },
                    ) {
                        ImageIcon(if (attachedImage != null) colors.accent else colors.textSecondary, 16.dp)
                    }

                    // Compact consumer capability pills inside composer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        // Today's Inbox & Scheduled Tasks hub pill
                        val hasInboxAlert = unreadInboxCount > 0
                        val hasActiveHub = hasInboxAlert || enabledScheduledCount > 0 || pendingInboxCount > 0
                        val hubLabel = when {
                            unreadInboxCount > 0 -> "动态·$unreadInboxCount"
                            pendingInboxCount > 0 -> "动态·$pendingInboxCount"
                            enabledScheduledCount > 0 -> "定时·$enabledScheduledCount"
                            else -> "动态"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (hasActiveHub) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    dismissKeyboard()
                                    onOpenTasks()
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            if (hasInboxAlert) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                )
                            } else {
                                InboxIcon(if (hasActiveHub) colors.accent else colors.textSecondary, 12.dp)
                            }
                            Text(
                                text = hubLabel,
                                color = if (hasActiveHub) colors.accent else colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        // Realtime Live Screen (Accessibility zero-ADB) 1-tap pill
                        val liveReady = liveScreenState.active || accessibilityState.connected
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (liveReady) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    dismissKeyboard()
                                    onOpenLiveScreen()
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            liveScreenState.active -> colors.accent
                                            accessibilityState.connected -> colors.online
                                            else -> colors.muted
                                        },
                                    ),
                            )
                            Text(
                                text = if (liveScreenState.active) "看屏中" else "看屏",
                                color = if (liveReady) colors.accent else colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        // Phone Twin live capability toggle (dedicated to Wireless ADB Virtual Display)
                        val activeVdId = if (displayReady) {
                            readiness.displayId?.takeIf {
                                it > 0 && it != PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID
                            }
                        } else {
                            null
                        }
                        val virtualDisplayReady = activeVdId != null
                        if (virtualDisplayReady || developerMode) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (virtualDisplayReady) colors.accentSoft else colors.surfaceAlt)
                                    .clickable {
                                        dismissKeyboard()
                                        if (activeVdId != null) {
                                            onOpenVirtualDisplay(activeVdId)
                                        } else {
                                            onOpenWireless()
                                        }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (virtualDisplayReady) colors.online else colors.muted),
                                )
                                Text(
                                    text = "分身",
                                    color = if (virtualDisplayReady) colors.accent else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        if (developerMode && approvalMode != ChatApprovalMode.ASK_SENSITIVE) {
                            val modeTag = if (approvalMode == ChatApprovalMode.TURBO) "全自动" else "免批"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(colors.surfaceAlt)
                                    .clickable {
                                        dismissKeyboard()
                                        showToolsSheet = true
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                ShieldIcon(colors.textSecondary, 11.dp)
                                Text(modeTag, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    // Morphing Send / Voice / Stop circular button
                    val canSend = draft.isNotBlank() || attachedImage != null
                    when {
                        isActiveTurn -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .semantics { contentDescription = "停止生成" }
                                    .clip(CircleShape)
                                    .background(colors.dangerSoft)
                                    .clickable {
                                        scope.launch { runCatching { runtime.agent.cancelChatTurn() } }
                                    },
                            ) {
                                StopSquareIcon(colors.danger, 13.dp)
                            }
                        }
                        voiceListening -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .semantics { contentDescription = "结束语音输入" }
                                    .clip(CircleShape)
                                    .background(colors.danger)
                                    .clickable { voiceSession.stop() },
                            ) {
                                StopSquareIcon(Color.White, 13.dp)
                            }
                        }
                        canSend -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .semantics { contentDescription = "发送消息" }
                                    .clip(CircleShape)
                                    .background(colors.accent)
                                    .clickable { sendPrompt(draft) },
                            ) {
                                ArrowUpIcon(Color.White, 17.dp)
                            }
                        }
                        else -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .semantics { contentDescription = "语音输入" }
                                    .clip(CircleShape)
                                    .background(colors.surfaceAlt)
                                    .clickable { toggleVoiceInput() },
                            ) {
                                MicIcon(colors.textSecondary, 17.dp)
                            }
                        }
                    }
                }
            }
        }

        // Floating toast overlay (zero layout shift!)
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 58.dp, start = 20.dp, end = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .shadow(6.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x24000000))
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.text)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(toastMessage.orEmpty(), color = colors.background, fontSize = 12.5.sp)
            }
        }
        }
    }

    pendingDeleteConv?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteConv = null },
            containerColor = colors.surface,
            title = { Text("删除这段对话？", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "「${target.title.ifBlank { "新对话" }}」删除后将无法恢复。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    pendingDeleteConv = null
                    scope.launch { runtime.agent.deleteConversation(id) }
                }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConv = null }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    if (showToolsSheet) {
        ComposerToolsSheet(
            runtime = runtime,
            includeMemory = includeMemory,
            onToggleMemory = { enabled ->
                includeMemory = enabled
                toastMessage = if (enabled) "已开启：对话将附带个人偏好记忆" else "已关闭偏好记忆附带"
            },
            onPickGallery = ::launchGalleryPick,
            onTakePhoto = ::launchCameraCapture,
            onOpenLiveScreen = onOpenLiveScreen,
            onOpenFiles = onOpenFiles,
            onOpenTasks = onOpenTasks,
            onOpenMemory = onOpenMemory,
            onLaunchQuickPopup = onLaunchQuickPopup,
            onDismiss = { showToolsSheet = false },
        )
    }
}

@Composable
private fun WelcomeStage(
    colors: PocketRunColors,
    unreadInboxCount: Int,
    pendingInboxCount: Int,
    enabledScheduledCount: Int,
    onOpenInbox: () -> Unit,
    onPickImage: () -> Unit,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..10 -> "早上好，今天想处理什么？"
            in 11..13 -> "中午好，有什么需要帮忙？"
            in 14..17 -> "下午好，今天想处理什么？"
            else -> "晚上好，随时为你待命"
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        PocketRunBrandMark(size = 68.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            text = greeting,
            color = colors.text,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "能识图、会联网、懂你习惯的随身 AI 助手",
            color = colors.muted,
            fontSize = 13.5.sp,
        )

        Spacer(Modifier.height(14.dp))
        if (pendingInboxCount > 0 || enabledScheduledCount > 0) {
            val summaryText = when {
                unreadInboxCount > 0 -> "今日有 $unreadInboxCount 条新简报 / 动态待阅读"
                pendingInboxCount > 0 -> "今日动态中心有 $pendingInboxCount 项待处理"
                else -> "$enabledScheduledCount 个定时助手运行中 · 今日动态中心"
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenInbox)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                InboxIcon(colors.accent, 16.dp)
                Text(
                    text = summaryText,
                    color = colors.accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("查看 ›", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                    .clickable {
                        onPickPrompt("帮我建一个每天早 8:30 的定时任务，自动联网搜集今天最值得关注的 3 条 AI 与生活科技早报")
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                ClockIcon(colors.accent, 15.dp)
                Text(
                    text = "每天早 8:30 自动为你推送专属早报",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("开启 ›", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(16.dp))

        val starters = listOf(
            StarterAction(
                title = "发张照片或截图，提取重点或翻译",
                icon = { ImageIcon(colors.accent, 16.dp) },
                onClick = onPickImage,
            ),
            StarterAction(
                title = "搜一下今天最热的 AI 与科技动态",
                icon = { GlobeIcon(colors.accent, 16.dp) },
                onClick = { onPickPrompt("搜一下今天最值得关注的 AI 与科技热点，整理 3 条简报并附来源") },
            ),
            StarterAction(
                title = "帮我规划今天的高效待办清单",
                icon = { SparkleIcon(colors.accent, 16.dp) },
                onClick = { onPickPrompt("帮我规划今天的高效待办清单，先问我 2 个简短问题了解情况") },
            ),
            StarterAction(
                title = "记住习惯：回复简短分点，先给结论",
                icon = { MemoryDotIcon(colors.accent, 15.dp) },
                onClick = { onPickPrompt("请记住我的偏好：以后回复尽量简短分点，优先给结论，少说废话。") },
            ),
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            starters.forEach { starter ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (colors.dark) 2.dp else 5.dp,
                            shape = RoundedCornerShape(20.dp),
                            ambientColor = Color(0x14000000),
                            spotColor = Color(0x10000000),
                        )
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.cardElevated)
                        .border(0.8.dp, colors.hairline, RoundedCornerShape(20.dp))
                        .clickable(onClick = starter.onClick)
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.accentSoft),
                    ) {
                        starter.icon()
                    }
                    Text(
                        text = starter.title,
                        color = colors.text,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageBlock(
    message: ChatMessage,
    expanded: Boolean,
    isSpeaking: Boolean,
    canRegenerate: Boolean,
    onToggleTraces: () -> Unit,
    onToggleSpeak: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onPinInbox: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenArtifact: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val artifacts = remember(message.tools) { extractArtifactPaths(message.tools) }
    val rememberedTrace = remember(message.tools) {
        message.tools.lastOrNull { it.tool == "memory.remember" }
    }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (message.tools.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleTraces)
                    .padding(vertical = 2.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(colors.online))
                Text(
                    text = "已完成 ${message.tools.size} 步操作",
                    color = colors.muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                ChevronIcon(colors.muted, if (expanded) "up" else "down", 11.dp)
            }
            if (expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .padding(12.dp),
                ) {
                    message.tools.forEachIndexed { idx, trace ->
                        Text(
                            text = "${idx + 1}. ${friendlyToolLabel(trace.tool)} · ${trace.summary}",
                            color = colors.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }

        MarkdownView(text = message.text, onCopyCode = onCopy)

        if (rememberedTrace != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.accentSoft)
                    .border(0.8.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(99.dp))
                    .clickable(onClick = onOpenMemory)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                SparkleIcon(colors.accent, 13.dp)
                Text(
                    text = rememberedTrace.summary.ifBlank { "已记住你的偏好" },
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
                Text(
                    text = "管理 ›",
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (artifacts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                artifacts.forEach { filePath ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(3.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x14000000))
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.cardElevated)
                            .clickable { onOpenArtifact(filePath) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        FolderIcon(colors.accent, 17.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(filePath, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("我的文件 · 点击预览或编辑", color = colors.muted, fontSize = 12.sp)
                        }
                        ChevronIcon(colors.muted, "right", 12.dp)
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(top = 2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onCopy(message.text)
                        copied = true
                    }
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                if (copied) {
                    CheckIcon(colors.online, 13.dp)
                    Text("已复制", color = colors.online, fontSize = 12.5.sp)
                } else {
                    CopyIcon(colors.muted, 13.dp)
                    Text("复制", color = colors.muted, fontSize = 12.5.sp)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleSpeak)
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                if (isSpeaking) {
                    StopSquareIcon(colors.accent, 11.dp)
                    Text("停止朗读", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                } else {
                    SpeakerIcon(colors.muted, 13.dp)
                    Text("朗读", color = colors.muted, fontSize = 12.5.sp)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onShare(message.text) }
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                ShareIcon(colors.muted, 13.dp)
                Text("分享", color = colors.muted, fontSize = 12.5.sp)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onPinInbox)
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                InboxIcon(colors.muted, 13.dp)
                Text("存动态", color = colors.muted, fontSize = 12.5.sp)
            }
            if (canRegenerate) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRegenerate)
                        .padding(vertical = 3.dp, horizontal = 3.dp),
                ) {
                    RefreshIcon(colors.muted, 13.dp)
                    Text("重说", color = colors.muted, fontSize = 12.5.sp)
                }
            }
        }
    }
}

@Composable
private fun LiveRuntimeBlock(
    runtimeState: ChatRuntimeStatus,
    isActiveTurn: Boolean,
    elapsedSec: Int,
    displayId: Int?,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onContinue: () -> Unit,
    onRetry: (() -> Unit)?,
    onSwitchModel: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val pulse = rememberInfiniteTransition(label = "pulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "dotAlpha",
    )

    // Strictly gate inline virtual-screen preview behind actual app.* tool usage in THIS turn!
    val turnUsesVirtualDisplay = runtimeState.activeTools.any { it.tool.startsWith("app.") } ||
        runtimeState.pendingApproval?.tool?.startsWith("app.") == true ||
        !runtimeState.latestPreviewUri.isNullOrBlank()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (isActiveTurn) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                val statusLabel = when (runtimeState.phase) {
                    ChatPhase.WAITING_APPROVAL -> "等待你的确认"
                    ChatPhase.TOOL_EXECUTING -> "正在执行第 ${runtimeState.activeTools.size + 1} 步…"
                    else -> if (runtimeState.streamingText.isEmpty()) "正在思考…" else "正在回复…"
                }
                Text(statusLabel, color = colors.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (elapsedSec > 0) {
                    Text("${elapsedSec}s", color = colors.muted.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
        }

        if (runtimeState.activeTools.isNotEmpty() && isActiveTurn) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                runtimeState.activeTools.takeLast(4).forEach { trace ->
                    Text(
                        text = "✓ ${friendlyToolLabel(trace.tool)} · ${trace.summary}",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Inline mini virtual-screen strip ONLY when this turn actually uses a Wireless-ADB virtual display
        if (turnUsesVirtualDisplay && isActiveTurn && displayId != null && displayId > 0 &&
            displayId != PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID
        ) {
            val previewBmp = remember(runtimeState.latestPreviewUri) {
                runtimeState.latestPreviewUri?.let { uriStr ->
                    runCatching {
                        val path = Uri.parse(uriStr).path ?: return@runCatching null
                        if (File(path).exists()) BitmapFactory.decodeFile(path) else null
                    }.getOrNull()
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .clickable { onOpenVirtualDisplay(displayId) }
                    .padding(10.dp),
            ) {
                if (previewBmp != null) {
                    Image(
                        bitmap = previewBmp.asImageBitmap(),
                        contentDescription = "分身画面缩略图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 36.dp, height = 56.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("手机分身正在操作应用", color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Text("点击放大查看实时画面或手动接管", color = colors.muted, fontSize = 12.sp)
                }
                ChevronIcon(colors.muted, "right", 12.dp)
            }
        }

        // Floating borderless approval card
        val pending = runtimeState.pendingApproval
        if (runtimeState.phase == ChatPhase.WAITING_APPROVAL && pending != null) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x1A000000))
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardElevated)
                    .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShieldIcon(colors.accent, 16.dp)
                    Text("需要你确认此操作", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "${friendlyToolLabel(pending.tool)} · ${pending.argumentsSummary.ifBlank { pending.target }}",
                    color = colors.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(
                        label = "拒绝",
                        bg = colors.surfaceAlt,
                        fg = colors.text,
                        modifier = Modifier.weight(1f),
                        onClick = { onReject(pending.requestNonce) },
                    )
                    PillButton(
                        label = "允许执行",
                        bg = colors.accentSoft,
                        fg = colors.accent,
                        modifier = Modifier.weight(1.3f),
                        onClick = { onApprove(pending.requestNonce) },
                    )
                }
            }
        }

        // Smooth native 60/120fps streaming Markdown
        if (runtimeState.streamingText.isNotEmpty() && isActiveTurn) {
            StreamingMarkdownView(
                text = runtimeState.streamingText,
                streaming = runtimeState.phase == ChatPhase.STREAMING,
                onCopyCode = onCopyCode,
            )
        }

        // Checkpoint continuation pill when hitting 200-step / 30min budget
        if (runtimeState.phase == ChatPhase.BUDGET_EXHAUSTED) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(
                    text = runtimeState.errorMessage ?: "本轮进度已自动保存",
                    color = colors.text,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                PillButton(
                    label = "继续执行",
                    bg = colors.accent,
                    fg = Color.White,
                    onClick = onContinue,
                )
            }
        }

        if (runtimeState.phase == ChatPhase.FAILED && !runtimeState.errorMessage.isNullOrBlank()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.dangerSoft)
                    .border(1.dp, colors.danger.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = runtimeState.errorMessage,
                    color = colors.danger,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onRetry != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surface)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            RefreshIcon(colors.text, 12.dp)
                            Text("重试", color = colors.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        text = "切换模型",
                        color = colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surface)
                            .clickable(onClick = onSwitchModel)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopCircleButton(
    colors: PocketRunColors,
    contentDescription: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .semantics {
                if (contentDescription.isNotEmpty()) this.contentDescription = contentDescription
            }
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        content()
    }
}

@Composable
private fun QuickChip(
    label: String,
    active: Boolean,
    icon: @Composable () -> Unit,
    colors: PocketRunColors,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .shadow(1.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x10000000))
            .clip(RoundedCornerShape(99.dp))
            .background(if (active) colors.accentSoft else colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        icon()
        Text(
            text = label,
            color = if (active) colors.accent else colors.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DrawerMenuItem(
    label: String,
    icon: @Composable () -> Unit,
    colors: PocketRunColors,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
    ) {
        icon()
        Text(label, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
    }
}

private data class StarterAction(
    val title: String,
    val icon: @Composable () -> Unit,
    val onClick: () -> Unit,
)

private fun consumerHeaderLabel(model: String, fallbackProfileName: String): String = when {
    model.isBlank() -> "PocketRun"
    model.contains("max", ignoreCase = true) || model.contains("pro", ignoreCase = true) ||
        model.contains("reasoner", ignoreCase = true) || model.contains("opus", ignoreCase = true) ->
        "PocketRun · 深度"
    model.contains("flash", ignoreCase = true) || model.contains("mini", ignoreCase = true) ->
        "PocketRun · 极速"
    model.contains("vl", ignoreCase = true) ->
        "PocketRun · 视觉"
    fallbackProfileName.isNotBlank() && !fallbackProfileName.contains("-") ->
        "PocketRun · ${fallbackProfileName.take(8)}"
    else -> "PocketRun"
}

private fun friendlyModelLabel(model: String): String = when {
    model.contains("qwen3.8-max", ignoreCase = true) -> "通义 Qwen 3.8 Max"
    model.contains("qwen3.8", ignoreCase = true) -> "通义 Qwen 3.8"
    model.contains("deepseek", ignoreCase = true) -> "DeepSeek"
    model.contains("claude", ignoreCase = true) -> "Claude"
    model.isBlank() -> "选择模型"
    else -> model.take(18)
}

private fun friendlyToolLabel(tool: String): String = when (tool) {
    "android.device_info" -> "读取设备信息"
    "workspace.list_files" -> "查看工作区文件"
    "workspace.read_file" -> "读取文件"
    "workspace.write_file" -> "保存文件"
    "linux.run_shell" -> "运行本机 Linux 命令"
    "app.list_apps" -> "查询已安装应用"
    "app.open" -> "打开目标应用"
    "app.observe" -> "观察当前屏幕"
    "app.tap" -> "点击屏幕"
    "app.swipe" -> "滑动屏幕"
    "app.input_text" -> "在应用输入文字"
    "app.press_key" -> "触发系统按键"
    "web.search" -> "联网搜索最新信息"
    "web.fetch" -> "读取网页正文"
    "schedule.list" -> "查看定时任务"
    "schedule.create" -> "创建定时任务"
    "schedule.delete" -> "删除定时任务"
    "memory.remember" -> "记住你的偏好"
    else -> tool
}

private fun extractArtifactPaths(tools: List<ChatToolTrace>): List<String> {
    val fileRegex = Regex("([a-zA-Z0-9._/-]+\\.(md|txt|csv|json|py|sh|kt|ts|js))")
    val paths = LinkedHashSet<String>()
    for (trace in tools) {
        if (trace.tool == "workspace.write_file" || trace.tool == "workspace.read_file") {
            fileRegex.findAll(trace.summary).forEach { match ->
                paths.add(match.groupValues[1])
            }
        }
    }
    return paths.toList()
}
