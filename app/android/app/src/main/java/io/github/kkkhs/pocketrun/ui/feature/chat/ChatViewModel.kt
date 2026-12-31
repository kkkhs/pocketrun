package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class ChatSessionSlice(
    val chatRuntime: ChatRuntimeStatus,
    val conversations: List<ChatConversation>,
    val activeConversation: ChatConversation?,
)

private data class ChatCatalogSlice(
    val modelConfig: ModelConfigUi,
    val modelProfiles: List<ModelProfileSummary>,
    val memoryNoteCount: Int,
    val workspaceFileCount: Int,
)

private data class ChatMissionEnvSlice(
    val scheduledTasks: List<ScheduledTask>,
    val inboxItems: List<AgentInboxItem>,
    val readiness: AndroidHostReadiness,
    val accessibilityConnected: Boolean,
    val liveScreenState: LiveScreenUiState,
)

private data class ChatPrefsSpeechSlice(
    val approvalMode: ChatApprovalMode,
    val developerMode: Boolean,
    val speakingItemId: String?,
    val elapsedSec: Int,
)

private data class ChatLocalState(
    val draft: String = "",
    val drawerQuery: String = "",
    val attachedImage: ChatImageAttachment? = null,
    val includeMemory: Boolean = true,
    val pendingDeleteConv: ChatConversation? = null,
    val clipboardSuggestion: ClipboardSuggestion? = null,
    val expandedTraces: Set<String> = emptySet(),
    val showToolsSheet: Boolean = false,
    val sendError: String? = null,
)

/**
 * UDF ViewModel driving the main chat experience, drawer search/delete confirmation,
 * multimodal attachments, clipboard suggestions, active turn elapsed timing, approvals,
 * and 200-step continuation turns.
 */
internal class ChatViewModel(
    private val chatPort: ChatSessionPort,
    private val modelConfigFlow: StateFlow<ModelConfigUi>,
    private val modelProfilesFlow: StateFlow<List<ModelProfileSummary>>,
    private val readinessFlow: StateFlow<AndroidHostReadiness>,
    private val missionPort: ChatMissionPort,
    private val approvalModeFlow: StateFlow<ChatApprovalMode>,
    private val developerModeFlow: StateFlow<Boolean>,
    private val accessibilityStateFlow: StateFlow<AccessibilityServiceState>,
    private val liveScreenStateFlow: StateFlow<LiveScreenUiState>,
    private val readAloudPort: ChatReadAloudPort,
    private val workspaceFilesFlow: StateFlow<List<WorkspaceFileItem>>,
    private val memoryFlow: StateFlow<MemorySnapshot>,
    private val systemPort: ChatSystemPort,
    private val mediaPort: ChatMediaPort,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val elapsedTickMs: Long = 1_000L,
    private val enableElapsedTicker: Boolean = true,
) : ViewModel() {
    private val localState = MutableStateFlow(ChatLocalState())
    private val elapsedSecFlow = MutableStateFlow(0)
    private var clipboardJob: Job? = null

    private val _effects = Channel<ChatUiEffect>(Channel.BUFFERED)
    val effects: Flow<ChatUiEffect> = _effects.receiveAsFlow()

    private val sessionSlice = combine(
        chatPort.chatRuntime,
        chatPort.conversations,
        chatPort.activeConversation,
    ) { status, convs, active ->
        ChatSessionSlice(status, convs, active)
    }

    private val catalogSlice = combine(
        modelConfigFlow,
        modelProfilesFlow,
        memoryFlow,
        workspaceFilesFlow,
    ) { config, profiles, memory, files ->
        ChatCatalogSlice(config, profiles, memory.notes.size, files.size)
    }

    private val missionEnvSlice = combine(
        missionPort.scheduledTasks,
        missionPort.inboxItems,
        readinessFlow,
        accessibilityStateFlow,
        liveScreenStateFlow,
    ) { tasks, inbox, readiness, a11y, live ->
        ChatMissionEnvSlice(tasks, inbox, readiness, a11y.connected, live)
    }

    private val prefsSpeechSlice = combine(
        approvalModeFlow,
        developerModeFlow,
        readAloudPort.speakingItemId,
        elapsedSecFlow,
    ) { approval, devMode, speaking, elapsed ->
        ChatPrefsSpeechSlice(approval, devMode, speaking, elapsed)
    }

    val uiState: StateFlow<ChatUiState> = combine(
        sessionSlice,
        catalogSlice,
        missionEnvSlice,
        prefsSpeechSlice,
        localState,
    ) { session, catalog, env, prefs, local ->
        deriveChatUiState(
            chatRuntime = session.chatRuntime,
            conversations = session.conversations,
            activeConversation = session.activeConversation,
            modelConfig = catalog.modelConfig,
            modelProfiles = catalog.modelProfiles,
            approvalMode = prefs.approvalMode,
            memoryNoteCount = catalog.memoryNoteCount,
            workspaceFileCount = catalog.workspaceFileCount,
            scheduledTasks = env.scheduledTasks,
            inboxItems = env.inboxItems,
            readiness = env.readiness,
            accessibilityConnected = env.accessibilityConnected,
            liveScreenState = env.liveScreenState,
            developerMode = prefs.developerMode,
            speakingItemId = prefs.speakingItemId,
            draft = local.draft,
            drawerQuery = local.drawerQuery,
            attachedImage = local.attachedImage,
            includeMemory = local.includeMemory,
            pendingDeleteConv = local.pendingDeleteConv,
            clipboardSuggestion = local.clipboardSuggestion,
            expandedTraces = local.expandedTraces,
            elapsedSec = prefs.elapsedSec,
            showToolsSheet = local.showToolsSheet,
            sendError = local.sendError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = deriveChatUiState(
            chatRuntime = chatPort.chatRuntime.value,
            conversations = chatPort.conversations.value,
            activeConversation = chatPort.activeConversation.value,
            modelConfig = modelConfigFlow.value,
            modelProfiles = modelProfilesFlow.value,
            approvalMode = approvalModeFlow.value,
            memoryNoteCount = memoryFlow.value.notes.size,
            workspaceFileCount = workspaceFilesFlow.value.size,
            scheduledTasks = missionPort.scheduledTasks.value,
            inboxItems = missionPort.inboxItems.value,
            readiness = readinessFlow.value,
            accessibilityConnected = accessibilityStateFlow.value.connected,
            liveScreenState = liveScreenStateFlow.value,
            developerMode = developerModeFlow.value,
            speakingItemId = readAloudPort.speakingItemId.value,
            draft = "",
            drawerQuery = "",
            attachedImage = null,
            includeMemory = true,
            pendingDeleteConv = null,
            clipboardSuggestion = null,
            expandedTraces = emptySet(),
            elapsedSec = 0,
            showToolsSheet = false,
            sendError = null,
        ),
    )

    init {
        if (enableElapsedTicker) {
            viewModelScope.launch {
                chatPort.chatRuntime
                    .map { (it.phase in ACTIVE_CHAT_PHASES) to it.taskId }
                    .distinctUntilChanged()
                    .collectLatest { (active, _) ->
                        if (!active) {
                            elapsedSecFlow.value = 0
                            return@collectLatest
                        }
                        val started = clockMillis()
                        while (true) {
                            elapsedSecFlow.value = ((clockMillis() - started) / 1000L).toInt().coerceAtLeast(0)
                            delay(elapsedTickMs)
                        }
                    }
            }
        }
    }

    fun onAction(action: ChatAction) {
        when (action) {
            is ChatAction.UpdateDraft -> localState.update { it.copy(draft = action.text) }
            is ChatAction.ConsumePrefill -> {
                if (action.prompt.isNotBlank()) {
                    localState.update { it.copy(draft = action.prompt) }
                }
            }
            is ChatAction.ApplyVoiceTranscript -> applyVoiceTranscript(action.baseDraft, action.transcript)
            is ChatAction.SendPrompt -> sendPrompt(
                rawText = action.text ?: localState.value.draft,
                imageOverride = localState.value.attachedImage,
                activity = action.activity,
            )
            ChatAction.CancelTurn -> cancelTurn()
            is ChatAction.ContinueAfterBudget -> sendPrompt(
                rawText = CONTINUE_BUDGET_PROMPT,
                imageOverride = localState.value.attachedImage,
                activity = action.activity,
            )
            is ChatAction.RegenerateFromMessage -> {
                val restored = action.message.imagePath?.let(mediaPort::loadImageAttachment)
                sendPrompt(action.message.text, imageOverride = restored, activity = action.activity)
            }
            is ChatAction.RetryLastUserMessage -> {
                val lastUser = uiState.value.messages.lastOrNull { it.role == "user" } ?: return
                val restored = lastUser.imagePath?.let(mediaPort::loadImageAttachment)
                sendPrompt(lastUser.text, imageOverride = restored, activity = action.activity)
            }
            is ChatAction.DecideApproval -> decideApproval(action.requestNonce, action.approve)
            ChatAction.CreateNewConversation -> createNewConversation()
            is ChatAction.SelectConversation -> selectConversation(action.conversationId, action.closeDrawer)
            is ChatAction.UpdateDrawerQuery -> localState.update { it.copy(drawerQuery = action.query) }
            ChatAction.ClearDrawerQuery -> localState.update { it.copy(drawerQuery = "") }
            is ChatAction.RequestDeleteConversation -> localState.update { it.copy(pendingDeleteConv = action.conversation) }
            ChatAction.CancelDeleteConversation -> localState.update { it.copy(pendingDeleteConv = null) }
            ChatAction.ConfirmDeleteConversation -> confirmDeleteConversation()
            ChatAction.RequestGalleryPick -> {
                _effects.trySend(ChatUiEffect.DismissKeyboard)
                _effects.trySend(ChatUiEffect.LaunchGalleryPicker)
            }
            ChatAction.RequestCameraCapture -> requestCameraCapture()
            is ChatAction.ImportImageUri -> importImageUri(action.uriString, action.fromCamera)
            ChatAction.RemoveAttachedImage -> localState.update { it.copy(attachedImage = null) }
            is ChatAction.RefreshClipboardSuggestion -> refreshClipboard(action.delayMs)
            is ChatAction.AcceptClipboardSuggestion -> acceptClipboardSuggestion(action.activity)
            ChatAction.DismissClipboardSuggestion -> dismissClipboardSuggestion()
            is ChatAction.ToggleTraces -> toggleTraces(action.messageId)
            is ChatAction.ToggleSpeak -> toggleSpeak(action.messageId, action.text)
            is ChatAction.CopyText -> {
                systemPort.copyToClipboard(action.text)
                emitToast("已复制到剪贴板")
            }
            is ChatAction.ShareText -> {
                systemPort.shareText(action.activity, action.text)
            }
            is ChatAction.PinToInbox -> pinToInbox(action.text)
            ChatAction.OpenToolsSheet -> {
                _effects.trySend(ChatUiEffect.DismissKeyboard)
                localState.update { it.copy(showToolsSheet = true) }
            }
            ChatAction.DismissToolsSheet -> localState.update { it.copy(showToolsSheet = false) }
            is ChatAction.ToggleIncludeMemory -> {
                localState.update { it.copy(includeMemory = action.enabled) }
                emitToast(
                    if (action.enabled) "已开启：对话将附带个人偏好记忆" else "已关闭偏好记忆附带",
                )
            }
            is ChatAction.SelectApprovalMode -> chatPort.setApprovalMode(action.mode)
            is ChatAction.ReportSendError -> localState.update { it.copy(sendError = action.message) }
            is ChatAction.ShowToast -> emitToast(action.message)
        }
    }

    private fun applyVoiceTranscript(baseDraft: String, transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        val combined = if (baseDraft.isBlank()) clean else "${baseDraft.trimEnd()} $clean"
        localState.update { it.copy(draft = combined) }
    }

    private fun sendPrompt(
        rawText: String,
        imageOverride: ChatImageAttachment?,
        activity: Activity?,
    ) {
        val clean = rawText.trim()
        if ((clean.isEmpty() && imageOverride == null) || uiState.value.isActiveTurn) return
        val includeMemory = localState.value.includeMemory
        _effects.trySend(ChatUiEffect.DismissKeyboard)
        _effects.trySend(ChatUiEffect.ScrollToBottom)
        localState.update {
            it.copy(
                draft = "",
                attachedImage = null,
                sendError = null,
            )
        }
        viewModelScope.launch {
            runCatching {
                chatPort.sendChatMessage(clean, includeMemory, activity, imageOverride)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                localState.update {
                    it.copy(
                        sendError = err.message ?: "发送失败，请检查模型配置。",
                        draft = clean,
                        attachedImage = imageOverride,
                    )
                }
            }
        }
    }

    private fun cancelTurn() {
        viewModelScope.launch {
            runCatching { chatPort.cancelChatTurn() }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun decideApproval(requestNonce: String, approve: Boolean) {
        viewModelScope.launch {
            runCatching { chatPort.decideApproval(requestNonce, approve) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(sendError = err.message) }
                }
        }
    }

    private fun createNewConversation() {
        _effects.trySend(ChatUiEffect.DismissKeyboard)
        viewModelScope.launch {
            runCatching { chatPort.createNewConversation() }
                .onSuccess { _effects.trySend(ChatUiEffect.CloseDrawer) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun selectConversation(conversationId: String, closeDrawer: Boolean) {
        viewModelScope.launch {
            runCatching { chatPort.selectConversation(conversationId) }
                .onSuccess {
                    if (closeDrawer) _effects.trySend(ChatUiEffect.CloseDrawer)
                }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun confirmDeleteConversation() {
        val target = localState.value.pendingDeleteConv ?: return
        localState.update { it.copy(pendingDeleteConv = null) }
        viewModelScope.launch {
            runCatching { chatPort.deleteConversation(target.id) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun requestCameraCapture() {
        _effects.trySend(ChatUiEffect.DismissKeyboard)
        runCatching { mediaPort.createCameraCaptureUri() }
            .onSuccess { uriString -> _effects.trySend(ChatUiEffect.LaunchCameraCapture(uriString)) }
            .onFailure { err -> localState.update { it.copy(sendError = "无法调用系统相机：${err.message}") } }
    }

    private fun importImageUri(uriString: String, fromCamera: Boolean) {
        viewModelScope.launch {
            runCatching { mediaPort.importImageAttachment(uriString) }
                .onSuccess { attachment ->
                    localState.update { it.copy(attachedImage = attachment, sendError = null) }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    val fallback = if (fromCamera) "拍照图片处理失败。" else "无法导入所选图片。"
                    localState.update { it.copy(sendError = err.message ?: fallback) }
                }
        }
    }

    private fun refreshClipboard(delayMs: Long) {
        clipboardJob?.cancel()
        clipboardJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            val suggestion = systemPort.peekClipboardSuggestion()
            localState.update { it.copy(clipboardSuggestion = suggestion) }
        }
    }

    private fun acceptClipboardSuggestion(activity: Activity?) {
        val clip = localState.value.clipboardSuggestion ?: return
        systemPort.dismissClipboardSuggestion(clip.hash)
        localState.update { it.copy(clipboardSuggestion = null) }
        sendPrompt(clip.prompt, imageOverride = null, activity = activity)
    }

    private fun dismissClipboardSuggestion() {
        val clip = localState.value.clipboardSuggestion ?: return
        systemPort.dismissClipboardSuggestion(clip.hash)
        localState.update { it.copy(clipboardSuggestion = null) }
    }

    private fun toggleTraces(messageId: String) {
        localState.update { state ->
            val next = if (messageId in state.expandedTraces) {
                state.expandedTraces - messageId
            } else {
                state.expandedTraces + messageId
            }
            state.copy(expandedTraces = next)
        }
    }

    private fun toggleSpeak(messageId: String, text: String) {
        readAloudPort.toggleSpeak(messageId, text) { err -> emitToast(err) }
    }

    private fun pinToInbox(content: String) {
        val conv = uiState.value.activeConversation
        viewModelScope.launch {
            runCatching {
                missionPort.pinMessageToInbox(
                    title = conv?.title.orEmpty(),
                    content = content,
                    conversationId = conv?.id,
                )
            }.onSuccess { emitToast("已收藏到「今日动态」") }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun emitToast(message: String) {
        _effects.trySend(ChatUiEffect.ShowToast(message))
    }

    companion object {
        internal const val CONTINUE_BUDGET_PROMPT = "请基于当前进度继续完成剩余步骤。"
    }
}
