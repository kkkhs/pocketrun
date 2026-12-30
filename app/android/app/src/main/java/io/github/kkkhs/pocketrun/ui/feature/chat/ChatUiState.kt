package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import androidx.compose.runtime.Immutable
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.ui.feature.sheets.ComposerToolsUiState

internal val ACTIVE_CHAT_PHASES: Set<ChatPhase> = setOf(
    ChatPhase.STREAMING,
    ChatPhase.WAITING_APPROVAL,
    ChatPhase.TOOL_EXECUTING,
)

internal val DEFAULT_CHAT_RUNTIME_STATUS = ChatRuntimeStatus(
    phase = ChatPhase.IDLE,
    conversationId = null,
    taskId = null,
    streamingText = "",
    pendingApproval = null,
    activeTools = emptyList(),
    rounds = 0,
    outputTokens = 0L,
    code = null,
    errorMessage = null,
    latestPreviewUri = null,
)

internal val DEFAULT_CHAT_READINESS = AndroidHostReadiness(
    packageUid = 0,
    linuxReady = false,
    rootfsGeneration = null,
    displayReady = false,
    displayEpoch = null,
    displayId = null,
)

@Immutable
internal data class ChatUiState(
    val chatRuntime: ChatRuntimeStatus = DEFAULT_CHAT_RUNTIME_STATUS,
    val conversations: List<ChatConversation> = emptyList(),
    val activeConversation: ChatConversation? = null,
    val modelConfig: ModelConfigUi = ModelConfigUi(),
    val modelProfiles: List<ModelProfileSummary> = emptyList(),
    val approvalMode: ChatApprovalMode = ChatApprovalMode.AUTO_SAFE,
    val memoryNoteCount: Int = 0,
    val workspaceFileCount: Int = 0,
    val enabledScheduledCount: Int = 0,
    val unreadInboxCount: Int = 0,
    val pendingInboxCount: Int = 0,
    val readiness: AndroidHostReadiness = DEFAULT_CHAT_READINESS,
    val accessibilityConnected: Boolean = false,
    val liveScreenActive: Boolean = false,
    val liveScreenStageLabel: String = "",
    val developerMode: Boolean = false,
    val speakingItemId: String? = null,
    val draft: String = "",
    val drawerQuery: String = "",
    val attachedImage: ChatImageAttachment? = null,
    val includeMemory: Boolean = true,
    val pendingDeleteConv: ChatConversation? = null,
    val clipboardSuggestion: ClipboardSuggestion? = null,
    val expandedTraces: Set<String> = emptySet(),
    val elapsedSec: Int = 0,
    val showToolsSheet: Boolean = false,
    val sendError: String? = null,
    val filteredConversations: List<ChatConversation> = emptyList(),
    val activeProfileLabel: String = "PocketRun",
) {
    val isActiveTurn: Boolean
        get() = chatRuntime.phase in ACTIVE_CHAT_PHASES

    val messages: List<ChatMessage>
        get() = activeConversation?.messages.orEmpty()

    val runtimeBelongsToActive: Boolean
        get() = chatRuntime.conversationId == null ||
            chatRuntime.conversationId == activeConversation?.id

    val isCurrentConversationActive: Boolean
        get() = isActiveTurn && runtimeBelongsToActive

    val hasOtherActiveConversation: Boolean
        get() = isActiveTurn && !runtimeBelongsToActive && !chatRuntime.conversationId.isNullOrBlank()

    val showWelcome: Boolean
        get() = messages.isEmpty() && !isCurrentConversationActive

    val canSend: Boolean
        get() = draft.isNotBlank() || attachedImage != null

    val composerToolsState: ComposerToolsUiState
        get() = ComposerToolsUiState(
            includeMemory = includeMemory,
            workspaceFileCount = workspaceFileCount,
            memoryNoteCount = memoryNoteCount,
            approvalMode = approvalMode,
            enabledScheduledCount = enabledScheduledCount,
            unreadInboxCount = unreadInboxCount,
            pendingInboxCount = pendingInboxCount,
            accessibilityConnected = accessibilityConnected,
            liveScreenActive = liveScreenActive,
            liveScreenStageLabel = liveScreenStageLabel,
        )
}

internal sealed interface ChatAction {
    data class UpdateDraft(val text: String) : ChatAction
    data class ConsumePrefill(val prompt: String) : ChatAction
    data class ApplyVoiceTranscript(val baseDraft: String, val transcript: String) : ChatAction
    data class SendPrompt(val text: String? = null, val activity: Activity? = null) : ChatAction
    data object CancelTurn : ChatAction
    data class ContinueAfterBudget(val activity: Activity? = null) : ChatAction
    data class RegenerateFromMessage(val message: ChatMessage, val activity: Activity? = null) : ChatAction
    data class RetryLastUserMessage(val activity: Activity? = null) : ChatAction
    data class DecideApproval(val requestNonce: String, val approve: Boolean) : ChatAction
    data object CreateNewConversation : ChatAction
    data class SelectConversation(val conversationId: String, val closeDrawer: Boolean = false) : ChatAction
    data class UpdateDrawerQuery(val query: String) : ChatAction
    data object ClearDrawerQuery : ChatAction
    data class RequestDeleteConversation(val conversation: ChatConversation) : ChatAction
    data object CancelDeleteConversation : ChatAction
    data object ConfirmDeleteConversation : ChatAction
    data object RequestGalleryPick : ChatAction
    data object RequestCameraCapture : ChatAction
    data class ImportImageUri(val uriString: String, val fromCamera: Boolean = false) : ChatAction
    data object RemoveAttachedImage : ChatAction
    data class RefreshClipboardSuggestion(val delayMs: Long = 0L) : ChatAction
    data class AcceptClipboardSuggestion(val activity: Activity? = null) : ChatAction
    data object DismissClipboardSuggestion : ChatAction
    data class ToggleTraces(val messageId: String) : ChatAction
    data class ToggleSpeak(val messageId: String, val text: String) : ChatAction
    data class CopyText(val text: String) : ChatAction
    data class ShareText(val activity: Activity?, val text: String) : ChatAction
    data class PinToInbox(val text: String) : ChatAction
    data object OpenToolsSheet : ChatAction
    data object DismissToolsSheet : ChatAction
    data class ToggleIncludeMemory(val enabled: Boolean) : ChatAction
    data class SelectApprovalMode(val mode: ChatApprovalMode) : ChatAction
    data class ReportSendError(val message: String) : ChatAction
    data class ShowToast(val message: String) : ChatAction
}

internal sealed interface ChatUiEffect {
    data class ShowToast(val message: String) : ChatUiEffect
    data object LaunchGalleryPicker : ChatUiEffect
    data class LaunchCameraCapture(val uriString: String) : ChatUiEffect
    data object ScrollToBottom : ChatUiEffect
    data object CloseDrawer : ChatUiEffect
    data object DismissKeyboard : ChatUiEffect
}

internal fun deriveChatUiState(
    chatRuntime: ChatRuntimeStatus,
    conversations: List<ChatConversation>,
    activeConversation: ChatConversation?,
    modelConfig: ModelConfigUi,
    modelProfiles: List<ModelProfileSummary>,
    approvalMode: ChatApprovalMode,
    memoryNoteCount: Int,
    workspaceFileCount: Int,
    scheduledTasks: List<ScheduledTask>,
    inboxItems: List<AgentInboxItem>,
    readiness: AndroidHostReadiness,
    accessibilityConnected: Boolean,
    liveScreenState: LiveScreenUiState,
    developerMode: Boolean,
    speakingItemId: String?,
    draft: String,
    drawerQuery: String,
    attachedImage: ChatImageAttachment?,
    includeMemory: Boolean,
    pendingDeleteConv: ChatConversation?,
    clipboardSuggestion: ClipboardSuggestion?,
    expandedTraces: Set<String>,
    elapsedSec: Int,
    showToolsSheet: Boolean,
    sendError: String?,
): ChatUiState {
    val q = drawerQuery.trim().lowercase()
    val filtered = if (q.isEmpty()) {
        conversations
    } else {
        conversations.filter { c ->
            c.title.lowercase().contains(q) ||
                c.messages.any { it.text.lowercase().contains(q) }
        }
    }
    val fullModelName = modelProfiles.firstOrNull { it.active }?.name?.ifBlank { null }
        ?: friendlyModelLabel(modelConfig.model)
    val profileLabel = if (developerMode) fullModelName else consumerHeaderLabel(modelConfig.model, fullModelName)

    return ChatUiState(
        chatRuntime = chatRuntime,
        conversations = conversations,
        activeConversation = activeConversation,
        modelConfig = modelConfig,
        modelProfiles = modelProfiles,
        approvalMode = approvalMode,
        memoryNoteCount = memoryNoteCount,
        workspaceFileCount = workspaceFileCount,
        enabledScheduledCount = scheduledTasks.count { it.enabled },
        unreadInboxCount = inboxItems.count { it.status == InboxItemStatus.UNREAD },
        pendingInboxCount = inboxItems.count { it.status != InboxItemStatus.DONE },
        readiness = readiness,
        accessibilityConnected = accessibilityConnected,
        liveScreenActive = liveScreenState.active,
        liveScreenStageLabel = liveScreenState.stageLabel,
        developerMode = developerMode,
        speakingItemId = speakingItemId,
        draft = draft,
        drawerQuery = drawerQuery,
        attachedImage = attachedImage,
        includeMemory = includeMemory,
        pendingDeleteConv = pendingDeleteConv,
        clipboardSuggestion = clipboardSuggestion,
        expandedTraces = expandedTraces,
        elapsedSec = elapsedSec,
        showToolsSheet = showToolsSheet,
        sendError = sendError,
        filteredConversations = filtered,
        activeProfileLabel = profileLabel,
    )
}

internal fun consumerHeaderLabel(model: String, fallbackProfileName: String): String = when {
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

internal fun friendlyModelLabel(model: String): String = when {
    model.contains("qwen3.8-max", ignoreCase = true) -> "通义 Qwen 3.8 Max"
    model.contains("qwen3.8", ignoreCase = true) -> "通义 Qwen 3.8"
    model.contains("deepseek", ignoreCase = true) -> "DeepSeek"
    model.contains("claude", ignoreCase = true) -> "Claude"
    model.isBlank() -> "选择模型"
    else -> model.take(18)
}

internal fun friendlyToolLabel(tool: String): String = when (tool) {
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

internal fun extractArtifactPaths(tools: List<ChatToolTrace>): List<String> {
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
