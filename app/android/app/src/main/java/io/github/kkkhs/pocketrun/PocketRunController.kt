package io.github.kkkhs.pocketrun

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.anthropic.models.messages.MessageParam
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AgentInboxStore
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.AndroidTaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.AppUiDecision
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatEngine
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.CleanupState
import io.github.kkkhs.pocketrun.taskhost.ConversationStore
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.HostBusyException
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.MemoryCodec
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.MemoryStore
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelCredentialStore
import io.github.kkkhs.pocketrun.taskhost.ModelMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ModelTransports
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskStore
import io.github.kkkhs.pocketrun.taskhost.SingleTaskContext
import io.github.kkkhs.pocketrun.taskhost.TaskHost
import io.github.kkkhs.pocketrun.taskhost.TaskHostBackendDeath
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPortRegistry
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class ModelConfigUi(
    val endpoint: String = ModelSettings.DEFAULT.endpoint,
    val model: String = ModelSettings.DEFAULT.model,
    val hasCredential: Boolean = false,
    val protocol: String = ModelSettings.DEFAULT.protocol.wireName,
)

data class WorkspaceFileItem(
    val path: String,
    val bytes: Long,
)

data class WorkspaceFileContentUi(
    val path: String,
    val content: String,
    val bytes: Int,
    val sha256: String,
)

data class ClipboardSuggestion(
    val hash: String,
    val isUrl: Boolean,
    val label: String,
    val prompt: String,
)

enum class ThemePreference(val wireName: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromWire(value: String?): ThemePreference = entries.firstOrNull { it.wireName == value } ?: SYSTEM
    }
}

/**
 * Pure-Kotlin Agent runtime controller.
 * Directly bridges ChatEngine, TaskHost, encrypted stores, and Android capabilities to Jetpack Compose
 * via push-driven StateFlows (zero 50ms JS bridge polling, zero JSON round-trips for streaming).
 */
internal class PocketRunController(private val context: Context) : Closeable {
    private val memoryStore = MemoryStore(context)
    private val scheduledTaskStore = ScheduledTaskStore(context, onChanged = ::onScheduledTasksChanged)
    private val adapter = AndroidTaskCapabilities(
        context = context,
        scheduledTaskRepository = scheduledTaskStore,
        onRememberPreference = ::rememberPreferenceFromAgent,
    )
    private val host = TaskHost(adapter, approvalTtlMillis = 120_000L)
    private val task = SingleTaskContext(host)
    private val modelStore = ModelCredentialStore(context)
    private val modelSeedPrefs = context.getSharedPreferences("pocketrun_model_seed", Context.MODE_PRIVATE)
    private val chatPrefs = context.getSharedPreferences("pocketrun_chat_prefs", Context.MODE_PRIVATE)
    private val conversationStore = ConversationStore(context)
    private val inboxStore = AgentInboxStore(context)
    private val voiceReadAloud = VoiceReadAloudController(context)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-Controller") }
    private val backendDeathWorker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-BackendDeath") }
    @Volatile private var disposed = false
    @Volatile private var activeScheduledRun: ActiveScheduledRun? = null
    @Volatile private var lastHandledClipHash: String = ""

    private data class ActiveScheduledRun(
        val taskId: String,
        val title: String,
        val previousApprovalMode: ChatApprovalMode,
        val isBackground: Boolean,
        val completion: CompletableDeferred<ChatRuntimeStatus>,
    )

    private val _chatRuntime = MutableStateFlow(
        ChatRuntimeStatus(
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
        ),
    )
    val chatRuntime: StateFlow<ChatRuntimeStatus> = _chatRuntime.asStateFlow()

    private val _conversations = MutableStateFlow<List<ChatConversation>>(emptyList())
    val conversations: StateFlow<List<ChatConversation>> = _conversations.asStateFlow()

    private val _activeConversation = MutableStateFlow<ChatConversation?>(null)
    val activeConversation: StateFlow<ChatConversation?> = _activeConversation.asStateFlow()

    private val _modelConfig = MutableStateFlow(ModelConfigUi())
    val modelConfig: StateFlow<ModelConfigUi> = _modelConfig.asStateFlow()

    private val _modelProfiles = MutableStateFlow<List<ModelProfileSummary>>(emptyList())
    val modelProfiles: StateFlow<List<ModelProfileSummary>> = _modelProfiles.asStateFlow()

    private val _approvalMode = MutableStateFlow(
        chatPrefs.getString(KEY_CHAT_APPROVAL_MODE, null)?.let(ChatApprovalMode::fromWireName)
            ?: ChatApprovalMode.AUTO_SAFE,
    )
    val approvalMode: StateFlow<ChatApprovalMode> = _approvalMode.asStateFlow()

    private val _memory = MutableStateFlow(MemorySnapshot(revision = "0", notes = emptyList()))
    val memory: StateFlow<MemorySnapshot> = _memory.asStateFlow()

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileItem>> = _workspaceFiles.asStateFlow()

    private val _scheduledTasks = MutableStateFlow<List<ScheduledTask>>(emptyList())
    val scheduledTasks: StateFlow<List<ScheduledTask>> = _scheduledTasks.asStateFlow()

    private val _inboxItems = MutableStateFlow<List<AgentInboxItem>>(emptyList())
    val inboxItems: StateFlow<List<AgentInboxItem>> = _inboxItems.asStateFlow()

    private val _readiness = MutableStateFlow(
        AndroidHostReadiness(
            packageUid = android.os.Process.myUid(),
            linuxReady = false,
            rootfsGeneration = null,
            displayReady = false,
            displayEpoch = null,
            displayId = null,
        ),
    )
    val readiness: StateFlow<AndroidHostReadiness> = _readiness.asStateFlow()

    private val _themePreference = MutableStateFlow(
        ThemePreference.fromWire(chatPrefs.getString(KEY_THEME_PREF, null)),
    )
    val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _developerMode = MutableStateFlow(chatPrefs.getBoolean(KEY_DEVELOPER_MODE, false))
    val developerMode: StateFlow<Boolean> = _developerMode.asStateFlow()

    val accessibilityState: StateFlow<AccessibilityServiceState> = PocketRunAccessibilityService.state

    private val _appControlMode = MutableStateFlow(
        AppControlMode.fromWire(chatPrefs.getString(KEY_APP_CONTROL_MODE, null)),
    )
    val appControlMode: StateFlow<AppControlMode> = _appControlMode.asStateFlow()

    private val _showCursorOverlay = MutableStateFlow(chatPrefs.getBoolean(KEY_SHOW_CURSOR_OVERLAY, true))
    val showCursorOverlay: StateFlow<Boolean> = _showCursorOverlay.asStateFlow()

    private val _showCaptionOverlay = MutableStateFlow(chatPrefs.getBoolean(KEY_SHOW_CAPTION_OVERLAY, true))
    val showCaptionOverlay: StateFlow<Boolean> = _showCaptionOverlay.asStateFlow()

    private val _liveVoicePlayback = MutableStateFlow(chatPrefs.getBoolean(KEY_LIVE_VOICE_PLAYBACK, true))
    val liveVoicePlayback: StateFlow<Boolean> = _liveVoicePlayback.asStateFlow()

    @Volatile internal var isLiveScreenActive: Boolean = false

    private val _bootstrapped = MutableStateFlow(false)
    val bootstrapped: StateFlow<Boolean> = _bootstrapped.asStateFlow()

    val speakingItemId: StateFlow<String?> = voiceReadAloud.speakingItemId

    fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit = {}) {
        voiceReadAloud.toggleSpeak(itemId, markdownText, onUnavailable)
    }

    fun stopSpeaking() {
        voiceReadAloud.stop()
    }

    private val chatEngine = ChatEngine(
        task = task,
        store = conversationStore,
        approveByPolicy = { nonce -> host.onAppUiDecision(nonce, AppUiDecision.APPROVE) },
        onLifecycleChange = ::onChatLifecycleChange,
        onStateChange = ::onChatStateChange,
    ).apply {
        setApprovalMode(_approvalMode.value)
    }

    private val displayDeathRegistration = TaskHostDisplayPortRegistry.addDeathListener(::onDisplayDeath)

    suspend fun bootstrap() = runSerialized {
        seedBuildDefaultModelIfNeeded()
        refreshModelLocked()
        refreshConversationsLocked(selectFirstIfEmpty = true)
        refreshMemoryLocked()
        refreshWorkspaceFilesLocked()
        refreshScheduledTasksLocked(syncAlarm = true)
        refreshInboxLocked()
        _readiness.value = adapter.readiness()
        _chatRuntime.value = chatEngine.state()
        _bootstrapped.value = true
    }

    suspend fun refreshAll() = runSerialized {
        refreshModelLocked()
        refreshConversationsLocked(selectFirstIfEmpty = false)
        refreshMemoryLocked()
        refreshWorkspaceFilesLocked()
        refreshScheduledTasksLocked(syncAlarm = false)
        refreshInboxLocked()
        _readiness.value = adapter.readiness()
    }

    suspend fun refreshReadiness(): AndroidHostReadiness = runSerialized {
        adapter.readiness().also { _readiness.value = it }
    }

    suspend fun prepareLinuxEnvironment(): AndroidHostReadiness = runSerialized {
        task.withoutActiveTask {
            adapter.prepareLinuxEnvironment()
            adapter.readiness().also { _readiness.value = it }
        }
    }

    suspend fun selectConversation(conversationId: String?) = runSerialized {
        if (conversationId.isNullOrBlank()) {
            _activeConversation.value = null
            return@runSerialized
        }
        val conv = conversationStore.get(conversationId)
        _activeConversation.value = conv
        _inboxItems.value = runCatching { inboxStore.markConversationRead(conversationId) }
            .getOrDefault(_inboxItems.value)
    }

    suspend fun createNewConversation() = runSerialized {
        _activeConversation.value = null
        refreshConversationsLocked(selectFirstIfEmpty = false)
    }

    suspend fun deleteConversation(conversationId: String) = runSerialized {
        if (chatEngine.state().conversationId == conversationId && chatEngine.isActive()) {
            chatEngine.cancel("CONVERSATION_DELETED")
        }
        val remaining = conversationStore.delete(conversationId)
        _conversations.value = remaining
        if (_activeConversation.value?.id == conversationId) {
            _activeConversation.value = null
        }
    }

    suspend fun resetConversations() = runSerialized {
        chatEngine.cancel("CONVERSATION_RESET")
        _conversations.value = conversationStore.resetUnreadable()
        _activeConversation.value = null
    }

    suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = runSerialized {
        sendChatMessageLocked(
            requestedConversationId = _activeConversation.value?.id,
            prompt = prompt,
            includeMemory = includeMemory,
            activity = activity,
            image = image,
        )
    }

    suspend fun importImageAttachment(uri: android.net.Uri): ChatImageAttachment = runSerialized {
        ImageAttachmentStore.importFromUri(context, uri)
    }

    fun loadImageAttachment(localPath: String): ChatImageAttachment? =
        ImageAttachmentStore.loadFromLocalPath(localPath)

    fun createCameraCaptureFileAndUri(): Pair<java.io.File, android.net.Uri> =
        ImageAttachmentStore.createCameraCaptureFileAndUri(context)

    private fun rememberPreferenceFromAgent(rawNote: String): Pair<String, Int> {
        val clean = rawNote.trim().replace('\r', ' ')
        val snap = memoryStore.snapshot()
        if (snap.notes.any { it.text.equals(clean, ignoreCase = true) }) {
            return "already_saved" to snap.notes.size
        }
        val targetId = if (snap.notes.size >= MemoryCodec.MAX_NOTES) snap.notes.first().id else ""
        val updated = memoryStore.save(snap.revision, targetId, clean, beforeCommit = {})
        _memory.value = updated
        return (if (targetId.isEmpty()) "saved" else "updated_oldest") to updated.notes.size
    }

    suspend fun sendLiveScreenMessage(
        conversationId: String?,
        prompt: String,
        liveObservation: String,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = runSerialized {
        sendChatMessageLocked(
            requestedConversationId = conversationId,
            prompt = prompt,
            includeMemory = true,
            activity = null,
            image = image,
            extraObservation = liveObservation,
        )
    }

    private fun sendChatMessageLocked(
        requestedConversationId: String?,
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment? = null,
        extraObservation: String = "",
    ): ChatRuntimeStatus {
        check(!disposed) { "对话模块已关闭。" }
        check(Build.VERSION.SDK_INT >= 26) { "需要 Android 8.0 及以上系统。" }
        seedBuildDefaultModelIfNeeded()
        requestChatNotificationPermissionOnce(activity)
        val credential = modelStore.load()
            ?: throw IllegalStateException("请先在「设置」中保存模型地址、模型名和 API Key。")
        val memorySelection = if (includeMemory) {
            val snap = memoryStore.snapshot()
            if (snap.notes.isNotEmpty()) {
                MemoryCodec.select(snap, snap.notes.takeLast(MemoryCodec.MAX_SELECTED).map { it.id })
            } else {
                null
            }
        } else {
            null
        }
        val ready = adapter.readiness()
        _readiness.value = ready
        val workspaceSummary = runCatching {
            adapter.listWorkspaceFileSummaries().take(20).joinToString(",") { it.first }
        }.getOrDefault("")
        val appStoreHint = if (ready.displayReady) {
            adapter.findInstalledAppStore()?.let { "; appStore=$it" }.orEmpty()
        } else {
            ""
        }
        val localClock = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", java.util.Locale.CHINA).format(java.util.Date())
        val timeZone = java.util.TimeZone.getDefault().id
        val enabledTasks = _scheduledTasks.value.count { it.enabled }
        val activeEngine = when {
            !ready.displayReady -> "none"
            ready.displayId == PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID -> "accessibility"
            else -> "virtual_display"
        }
        val fgApp = PocketRunAccessibilityService.state.value.foregroundPackage
        val fgHint = if (fgApp.isNotBlank()) "; foregroundApp=$fgApp" else ""
        val extraHint = if (extraObservation.isNotBlank()) "; $extraObservation" else ""
        val observation = "localDateTime=$localClock [$timeZone]; webSearchReady=true; scheduledTasksEnabled=$enabledTasks; " +
            "androidReady=true; workspaceReady=true; workspaceFiles=[$workspaceSummary]; " +
            "linuxReady=${ready.linuxReady} (autoPreparesOnFirstRun=true); " +
            "controlMode=$activeEngine; displayReady=${ready.displayReady}; displayId=${ready.displayId}; displayEpoch=${ready.displayEpoch}" +
            "$appStoreHint$fgHint; approvalMode=${chatEngine.approvalMode().wireName}$extraHint"
        val source = ModelTransports.create(credential, ModelMode.CHAT)
        try {
            val status = chatEngine.send(requestedConversationId, prompt, source, observation, memorySelection, image)
            _chatRuntime.value = status
            refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
            return status
        } catch (error: HostBusyException) {
            source.close()
            throw IllegalStateException("当前已有任务正在执行，请等待完成或先取消。")
        } catch (error: Exception) {
            source.close()
            throw IllegalStateException(friendlyChatError(error))
        }
    }

    suspend fun createScheduledTask(
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask = runSerialized {
        scheduledTaskStore.create(
            title = title,
            prompt = prompt,
            scheduleKind = scheduleKind,
            hour = hour,
            minute = minute,
            intervalHours = intervalHours,
        )
    }

    suspend fun toggleScheduledTask(taskId: String, enabled: Boolean): List<ScheduledTask> = runSerialized {
        scheduledTaskStore.setEnabled(taskId, enabled)
    }

    suspend fun updateScheduledTask(
        taskId: String,
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask = runSerialized {
        scheduledTaskStore.update(
            id = taskId,
            title = title,
            prompt = prompt,
            scheduleKind = scheduleKind,
            hour = hour,
            minute = minute,
            intervalHours = intervalHours,
        )
    }

    suspend fun deleteScheduledTask(taskId: String): List<ScheduledTask> = runSerialized {
        scheduledTaskStore.delete(taskId)
    }

    suspend fun pinMessageToInbox(title: String, content: String, conversationId: String?): List<AgentInboxItem> =
        runSerialized {
            val entry = AgentInboxItem(
                id = AgentInboxCodec.newItemId(),
                kind = InboxItemKind.BRIEFING,
                title = title.ifBlank { "收藏的助手回复" }.take(40),
                summary = AgentInboxCodec.cleanSummaryPreview(content),
                conversationId = conversationId,
                createdAtMillis = System.currentTimeMillis(),
                status = InboxItemStatus.UNREAD,
            )
            inboxStore.add(entry).also { _inboxItems.value = it }
        }

    suspend fun markInboxItemStatus(itemId: String, status: InboxItemStatus): List<AgentInboxItem> = runSerialized {
        inboxStore.markStatus(itemId, status).also { _inboxItems.value = it }
    }

    suspend fun markAllInboxRead(): List<AgentInboxItem> = runSerialized {
        inboxStore.markAllRead().also { _inboxItems.value = it }
    }

    suspend fun deleteInboxItem(itemId: String): List<AgentInboxItem> = runSerialized {
        inboxStore.delete(itemId).also { _inboxItems.value = it }
    }

    suspend fun clearDoneInboxItems(): List<AgentInboxItem> = runSerialized {
        inboxStore.clearDone().also { _inboxItems.value = it }
    }

    suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String {
        val started = runSerialized {
            startScheduledTaskLocked(taskId = taskId, isBackground = false, activity = activity)
        }
        return started.first
    }

    suspend fun runDueScheduledTasks(triggerTaskId: String?) {
        val dueIds = runSerialized {
            seedBuildDefaultModelIfNeeded()
            refreshScheduledTasksLocked(syncAlarm = false)
            val now = System.currentTimeMillis()
            val all = scheduledTaskStore.list()
            val target = triggerTaskId?.let { id -> all.firstOrNull { it.id == id && it.enabled } }
            val due = all.filter { it.enabled && it.nextRunAtMillis in 1..(now + 90_000L) }
                .sortedBy { it.nextRunAtMillis }
            buildList {
                if (target != null) add(target.id)
                due.forEach { if (it.id !in this) add(it.id) }
            }
        }
        if (dueIds.isEmpty()) {
            runSerialized { refreshScheduledTasksLocked(syncAlarm = true) }
            AgentForegroundService.stop(context, notifyDone = false)
            return
        }
        for (taskId in dueIds) {
            val started = runCatching {
                runSerialized {
                    startScheduledTaskLocked(taskId = taskId, isBackground = true, activity = null)
                }
            }.getOrNull() ?: continue
            // Wait up to 3 minutes for the scheduled briefing turn to settle before releasing FGS.
            withTimeoutOrNull(180_000L) { started.second.await() }
        }
        runSerialized { refreshScheduledTasksLocked(syncAlarm = true) }
    }

    private fun startScheduledTaskLocked(
        taskId: String,
        isBackground: Boolean,
        activity: Activity?,
    ): Pair<String, CompletableDeferred<ChatRuntimeStatus>> {
        if (chatEngine.isActive()) {
            throw IllegalStateException("当前已有对话任务正在执行，请等待完成或先取消。")
        }
        val scheduled = scheduledTaskStore.get(taskId)
            ?: throw IllegalStateException("定时任务不存在。")
        val credential = modelStore.load()
        if (credential == null) {
            scheduledTaskStore.recordCompletion(
                id = taskId,
                succeeded = false,
                summary = "未配置模型 API Key，请先在「设置」中保存。",
                conversationId = null,
            )
            throw IllegalStateException("请先在「设置」中保存模型地址、模型名和 API Key。")
        }
        scheduledTaskStore.markRunning(taskId)
        val convTitle = "「定时」${scheduled.title}".take(36)
        val conversation = conversationStore.create(convTitle)
        val prevMode = chatEngine.approvalMode()
        if (prevMode == ChatApprovalMode.ASK_SENSITIVE) {
            chatEngine.setApprovalMode(ChatApprovalMode.AUTO_SAFE)
        }
        val deferred = CompletableDeferred<ChatRuntimeStatus>()
        activeScheduledRun = ActiveScheduledRun(
            taskId = scheduled.id,
            title = scheduled.title,
            previousApprovalMode = prevMode,
            isBackground = isBackground,
            completion = deferred,
        )
        try {
            sendChatMessageLocked(
                requestedConversationId = conversation.id,
                prompt = scheduled.prompt,
                includeMemory = true,
                activity = activity,
            )
            return conversation.id to deferred
        } catch (error: Throwable) {
            chatEngine.setApprovalMode(prevMode)
            activeScheduledRun = null
            scheduledTaskStore.recordCompletion(
                id = scheduled.id,
                succeeded = false,
                summary = error.message.orEmpty().ifBlank { "启动失败" },
                conversationId = conversation.id,
            )
            deferred.completeExceptionally(error)
            throw error
        }
    }

    suspend fun cancelChatTurn(): ChatRuntimeStatus = runSerialized {
        val status = chatEngine.cancel()
        _chatRuntime.value = status
        refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
        status
    }

    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean = runSerialized {
        val decision = if (approve) AppUiDecision.APPROVE else AppUiDecision.REJECT
        val accepted = host.onAppUiDecision(requestNonce, decision)
        if (!accepted) throw IllegalStateException("该审批已过期或已被处理。")
        true
    }

    fun setApprovalMode(mode: ChatApprovalMode) {
        chatPrefs.edit().putString(KEY_CHAT_APPROVAL_MODE, mode.wireName).apply()
        chatEngine.setApprovalMode(mode)
        _approvalMode.value = mode
    }

    fun setThemePreference(pref: ThemePreference) {
        chatPrefs.edit().putString(KEY_THEME_PREF, pref.wireName).apply()
        _themePreference.value = pref
    }

    fun setDeveloperMode(enabled: Boolean) {
        chatPrefs.edit().putBoolean(KEY_DEVELOPER_MODE, enabled).apply()
        _developerMode.value = enabled
    }

    fun setAppControlMode(mode: AppControlMode) {
        chatPrefs.edit().putString(KEY_APP_CONTROL_MODE, mode.wire).apply()
        _appControlMode.value = mode
        runCatching { worker.execute { if (!disposed) _readiness.value = adapter.readiness() } }
    }

    fun setShowCursorOverlay(enabled: Boolean) {
        chatPrefs.edit().putBoolean(KEY_SHOW_CURSOR_OVERLAY, enabled).apply()
        _showCursorOverlay.value = enabled
    }

    fun setShowCaptionOverlay(enabled: Boolean) {
        chatPrefs.edit().putBoolean(KEY_SHOW_CAPTION_OVERLAY, enabled).apply()
        _showCaptionOverlay.value = enabled
    }

    fun setLiveVoicePlayback(enabled: Boolean) {
        chatPrefs.edit().putBoolean(KEY_LIVE_VOICE_PLAYBACK, enabled).apply()
        _liveVoicePlayback.value = enabled
    }

    fun openAccessibilitySettings(): Boolean {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
    }

    suspend fun saveModelProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ) = runSerialized {
        try {
            chatEngine.cancel("MODEL_CONFIG_CHANGED")
            val settings = ModelSettings(endpoint.trim(), model.trim(), ModelProtocol.fromWireName(protocol))
            modelStore.saveProfile(id, name.trim(), settings, apiKey.trim())
            modelSeedPrefs.edit().putBoolean(KEY_USER_CLEARED_MODEL, false).apply()
            refreshModelLocked()
        } catch (error: Exception) {
            throw IllegalStateException(friendlyModelError(error))
        }
    }

    suspend fun testModelConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long {
        val credential = runSerialized {
            try {
                val effectiveKey = apiKey.trim().ifEmpty {
                    modelStore.load()?.apiKey ?: throw IllegalStateException("MODEL_CREDENTIAL_REQUIRED")
                }
                val settings = ModelSettings(endpoint.trim(), model.trim(), ModelProtocol.fromWireName(protocol))
                ModelCredential(settings, effectiveKey)
            } catch (error: Exception) {
                throw IllegalStateException(friendlyModelError(error))
            }
        }
        val started = System.currentTimeMillis()
        val transport = ModelTransports.create(credential, ModelMode.CHAT)
        val resultDeferred = CompletableDeferred<Result<com.anthropic.models.messages.Message>>()
        val pending = transport.requestStreaming(
            history = listOf(MessageParam.ofUser("Reply OK")),
            onTextDelta = {},
        ) { res ->
            resultDeferred.complete(res)
        }
        return try {
            val outcome = withTimeoutOrNull(18_000L) { resultDeferred.await() }
            if (outcome == null) {
                pending.close()
                throw IllegalStateException("连接超时（18s），请检查网络或接口地址。")
            }
            outcome.getOrElse { err ->
                throw IllegalStateException(ChatEngine.friendlyTransportError(err))
            }
            (System.currentTimeMillis() - started).coerceAtLeast(1L)
        } finally {
            runCatching { pending.close() }
            runCatching { transport.close() }
        }
    }

    suspend fun activateModelProfile(id: String) = runSerialized {
        try {
            chatEngine.cancel("MODEL_CONFIG_CHANGED")
            modelStore.activateProfile(id)
            modelSeedPrefs.edit().putBoolean(KEY_USER_CLEARED_MODEL, false).apply()
            refreshModelLocked()
        } catch (error: Exception) {
            throw IllegalStateException(friendlyModelError(error))
        }
    }

    suspend fun deleteModelProfile(id: String) = runSerialized {
        try {
            chatEngine.cancel("MODEL_CONFIG_CHANGED")
            val remaining = modelStore.deleteProfile(id)
            if (remaining.isEmpty()) {
                modelSeedPrefs.edit().putBoolean(KEY_USER_CLEARED_MODEL, true).apply()
            }
            refreshModelLocked()
        } catch (error: Exception) {
            throw IllegalStateException(friendlyModelError(error))
        }
    }

    suspend fun saveMemoryNote(noteId: String, text: String) = runSerialized {
        val current = memoryStore.snapshot()
        val updated = memoryStore.save(current.revision, noteId, text) {
            chatEngine.cancel("MEMORY_CHANGED")
        }
        _memory.value = updated
    }

    suspend fun deleteMemoryNote(noteId: String) = runSerialized {
        val current = memoryStore.snapshot()
        val updated = memoryStore.delete(current.revision, noteId) {
            chatEngine.cancel("MEMORY_CHANGED")
        }
        _memory.value = updated
    }

    suspend fun clearMemory() = runSerialized {
        val current = memoryStore.snapshot()
        val updated = memoryStore.clear(current.revision) {
            chatEngine.cancel("MEMORY_CHANGED")
        }
        _memory.value = updated
    }

    suspend fun refreshWorkspaceFiles(): List<WorkspaceFileItem> = runSerialized {
        refreshWorkspaceFilesLocked()
        _workspaceFiles.value
    }

    suspend fun readWorkspaceFile(relativePath: String): WorkspaceFileContentUi = runSerialized {
        val read = adapter.readWorkspaceFileDirect(relativePath)
        WorkspaceFileContentUi(read.relativePath, read.content, read.bytes, read.sha256)
    }

    suspend fun writeWorkspaceFile(relativePath: String, content: String): WorkspaceFileContentUi = runSerialized {
        val written = adapter.writeWorkspaceFileDirect(relativePath, content)
        val read = adapter.readWorkspaceFileDirect(written.relativePath)
        refreshWorkspaceFilesLocked()
        WorkspaceFileContentUi(read.relativePath, read.content, read.bytes, read.sha256)
    }

    suspend fun deleteWorkspaceFile(relativePath: String) = runSerialized {
        adapter.deleteWorkspaceFileDirect(relativePath)
        refreshWorkspaceFilesLocked()
    }

    suspend fun importTextDocument(uri: android.net.Uri): WorkspaceFileContentUi = runSerialized {
        val rawName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        val safeName = sanitizeWorkspaceFileName(rawName, fallbackPrefix = "import")
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取所选文档。")
        val rawBytes = stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_IMPORT_TEXT_BYTES) {
                    throw IllegalStateException("文本文档超过 12 KB 上限，请精简后再导入。")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        if (rawBytes.isEmpty()) throw IllegalStateException("所选文件内容为空。")
        if (rawBytes.any { it == 0.toByte() }) {
            throw IllegalStateException("暂仅支持纯文本文件（.md / .txt / .csv / .json）。")
        }
        val text = String(rawBytes, Charsets.UTF_8)
        val written = adapter.writeWorkspaceFileDirect(safeName, text)
        val read = adapter.readWorkspaceFileDirect(written.relativePath)
        refreshWorkspaceFilesLocked()
        WorkspaceFileContentUi(read.relativePath, read.content, read.bytes, read.sha256)
    }

    fun copyToClipboard(text: String): Boolean = runCatching {
        val clipped = text.take(32_768)
        lastHandledClipHash = clipDigest(clipped.trim())
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("PocketRun", clipped))
        true
    }.getOrDefault(false)

    fun shareText(activity: Activity?, text: String): Boolean = runCatching {
        val clean = text.trim().take(32_768)
        if (clean.isEmpty()) return false
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        val chooser = Intent.createChooser(sendIntent, "分享内容").apply {
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (activity != null) activity.startActivity(chooser) else context.startActivity(chooser)
        true
    }.getOrDefault(false)

    fun peekClipboardSuggestion(): ClipboardSuggestion? = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        if (!clipboard.hasPrimaryClip()) return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        // Skip our own copied replies so copying an assistant message never suggests summarizing itself.
        if (clip.description?.label?.toString() == "PocketRun") return null
        val raw = clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        if (raw.length < 14 || raw.length > 1_800) return null
        val digest = clipDigest(raw)
        if (digest == lastHandledClipHash) return null
        val isSingleUrl = raw.startsWith("https://") && !raw.any { it.isWhitespace() } && raw.length <= 512
        if (isSingleUrl) {
            val host = runCatching { java.net.URI(raw).host?.removePrefix("www.") }.getOrNull().orEmpty()
            val label = if (host.isNotBlank()) "总结刚复制的链接（$host）" else "总结刚复制的网页链接"
            ClipboardSuggestion(
                hash = digest,
                isUrl = true,
                label = label,
                prompt = "请使用 web_fetch 读取并总结这个网页的核心要点：\n$raw",
            )
        } else if (raw.length >= 24) {
            ClipboardSuggestion(
                hash = digest,
                isUrl = false,
                label = "处理刚复制的内容（${raw.length}字）",
                prompt = "请帮我提炼、整理或总结这段刚复制的内容：\n$raw",
            )
        } else {
            null
        }
    }.getOrNull()

    fun dismissClipboardSuggestion(hash: String) {
        if (hash.isNotBlank()) lastHandledClipHash = hash
    }

    private fun clipDigest(text: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    fun openWirelessDebuggingSettings(): Boolean {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        val highlightArgs = Bundle().apply {
            putString(EXTRA_FRAGMENT_ARG_KEY, KEY_WIRELESS_DEBUGGING)
        }
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(EXTRA_FRAGMENT_ARG_KEY, KEY_WIRELESS_DEBUGGING)
            .putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, highlightArgs)
            .addFlags(flags)
        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).addFlags(flags)
        return runCatching {
            context.startActivity(devIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(fallbackIntent)
                true
            }.getOrDefault(false)
        }
    }

    fun exitSplitScreenIfNeeded(activity: Activity?): Boolean {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !activity.isInMultiWindowMode) {
            return false
        }
        activity.runOnUiThread {
            runCatching {
                val homeIntent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val selfIntent = Intent(activity, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                    )
                }
                activity.startActivities(arrayOf(homeIntent, selfIntent))
            }
        }
        return true
    }

    private fun onChatStateChange(status: ChatRuntimeStatus) {
        _chatRuntime.value = status
        if (status.phase in setOf(
                ChatPhase.COMPLETED,
                ChatPhase.CANCELLED,
                ChatPhase.FAILED,
                ChatPhase.BUDGET_EXHAUSTED,
            )
        ) {
            val scheduled = activeScheduledRun
            runCatching {
                worker.execute {
                    if (disposed) return@execute
                    refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
                    refreshWorkspaceFilesLocked()
                    val conv = status.conversationId?.let { runCatching { conversationStore.get(it) }.getOrNull() }
                    val lastAssistant = conv?.messages?.lastOrNull { it.role == "assistant" }
                    val assistantReply = lastAssistant?.text.orEmpty()
                    val isBackground = !MainActivity.isInForeground && !QuickPromptActivity.isInForeground
                    if (scheduled != null && activeScheduledRun === scheduled) {
                        activeScheduledRun = null
                        chatEngine.setApprovalMode(scheduled.previousApprovalMode)
                        val summary = when (status.phase) {
                            ChatPhase.COMPLETED -> assistantReply.ifBlank { "已完成定时任务" }
                            ChatPhase.CANCELLED -> "任务已取消"
                            else -> status.errorMessage.orEmpty().ifBlank { "执行未完成（${status.code ?: status.phase.name}）" }
                        }
                        runCatching {
                            scheduledTaskStore.recordCompletion(
                                id = scheduled.taskId,
                                succeeded = status.phase == ChatPhase.COMPLETED,
                                summary = summary,
                                conversationId = status.conversationId,
                            )
                        }
                        runCatching {
                            val webHits = lastAssistant?.tools?.count { it.tool == "web.search" || it.tool == "web.fetch" } ?: 0
                            val entry = AgentInboxItem(
                                id = AgentInboxCodec.newItemId(),
                                kind = if (status.phase == ChatPhase.COMPLETED) InboxItemKind.BRIEFING else InboxItemKind.ALERT,
                                title = scheduled.title,
                                summary = AgentInboxCodec.cleanSummaryPreview(summary),
                                conversationId = status.conversationId,
                                taskId = scheduled.taskId,
                                sourceCount = webHits,
                                createdAtMillis = System.currentTimeMillis(),
                                status = InboxItemStatus.UNREAD,
                            )
                            _inboxItems.value = inboxStore.add(entry)
                        }
                        scheduled.completion.complete(status)
                    } else if (status.phase == ChatPhase.COMPLETED && lastAssistant != null) {
                        val activeConv = checkNotNull(conv)
                        // Record meaningful research digests, file artifacts, or background deliveries into Today's Inbox.
                        val webHits = lastAssistant.tools.count { it.tool == "web.search" || it.tool == "web.fetch" }
                        val wroteFile = lastAssistant.tools.any { it.tool == "workspace.write_file" }
                        if (webHits > 0 || wroteFile || isBackground) {
                            val kind = when {
                                wroteFile -> InboxItemKind.ARTIFACT
                                webHits > 0 -> InboxItemKind.RESEARCH
                                else -> InboxItemKind.BRIEFING
                            }
                            val artifactPath = if (wroteFile) {
                                Regex("([a-zA-Z0-9._/-]+\\.(md|txt|csv|json|py|sh|kt|ts|js))")
                                    .find(lastAssistant.tools.lastOrNull { it.tool == "workspace.write_file" }?.summary.orEmpty())
                                    ?.groupValues?.get(1)
                            } else {
                                null
                            }
                            val entry = AgentInboxItem(
                                id = AgentInboxCodec.newItemId(),
                                kind = kind,
                                title = activeConv.title.ifBlank { if (wroteFile) "新建文件产出" else "联网调研简报" },
                                summary = AgentInboxCodec.cleanSummaryPreview(assistantReply.ifBlank { "已完成任务" }),
                                conversationId = activeConv.id,
                                artifactPath = artifactPath,
                                sourceCount = webHits,
                                createdAtMillis = System.currentTimeMillis(),
                                status = if (isBackground || wroteFile) InboxItemStatus.UNREAD else InboxItemStatus.READ,
                            )
                            runCatching { _inboxItems.value = inboxStore.add(entry) }
                        }
                    }
                }
            }
        }
    }

    private fun onChatLifecycleChange(phase: ChatPhase, detail: String?, stepsCount: Int) {
        if (isLiveScreenActive) return
        val isBackground = !MainActivity.isInForeground && !QuickPromptActivity.isInForeground
        val scheduled = activeScheduledRun
        val runningTitle = if (scheduled != null) "定时助手「${scheduled.title}」" else "PocketRun 正在运行"
        val currentConvId = chatEngine.state().conversationId
        when (phase) {
            ChatPhase.STREAMING -> {
                val body = if (stepsCount > 0) "已完成 $stepsCount 步，正在整理回复…" else "正在思考并生成回复…"
                AgentForegroundService.update(context, runningTitle, body, steps = stepsCount)
            }
            ChatPhase.TOOL_EXECUTING -> {
                val action = when {
                    detail?.startsWith("web.") == true -> "正在联网检索最新信息…"
                    detail?.startsWith("schedule.") == true -> "正在配置定时助手任务…"
                    detail?.startsWith("app.") == true -> "正在手机分身中操作应用…"
                    detail?.startsWith("workspace.") == true -> "正在处理你的文件…"
                    detail?.startsWith("linux.") == true -> "正在执行本机任务…"
                    else -> "正在执行第 ${stepsCount + 1} 步操作…"
                }
                AgentForegroundService.update(context, runningTitle, action, steps = stepsCount)
            }
            ChatPhase.WAITING_APPROVAL -> {
                val pending = chatEngine.state().pendingApproval
                val summary = if (pending != null) {
                    "${pending.tool} · ${pending.argumentsSummary.ifBlank { pending.target }}"
                } else {
                    "点击返回 PocketRun 确认下一步操作"
                }
                AgentForegroundService.update(
                    context = context,
                    title = "需要你的确认",
                    body = summary,
                    steps = stepsCount,
                    approvalNonce = pending?.requestNonce,
                    approvalSummary = summary,
                )
            }
            ChatPhase.COMPLETED -> {
                val preview = detail?.replace('\n', ' ')?.trim()?.take(100).orEmpty()
                val doneTitle = if (scheduled != null) "定时简报「${scheduled.title}」已送达" else "PocketRun 任务已完成"
                AgentForegroundService.stop(
                    context,
                    notifyDone = isBackground || scheduled?.isBackground == true,
                    title = doneTitle,
                    body = preview.ifBlank { "点击查看回复详情" },
                    conversationId = currentConvId,
                )
            }
            ChatPhase.FAILED, ChatPhase.BUDGET_EXHAUSTED -> {
                val failTitle = if (scheduled != null) "定时任务「${scheduled.title}」未完成" else "任务已暂停"
                AgentForegroundService.stop(
                    context,
                    notifyDone = isBackground || scheduled?.isBackground == true,
                    title = failTitle,
                    body = detail?.take(60).orEmpty().ifBlank { "点击返回查看原因" },
                    conversationId = currentConvId,
                )
            }
            ChatPhase.CANCELLED, ChatPhase.CLOSED, ChatPhase.IDLE -> {
                AgentForegroundService.stop(context, notifyDone = false)
            }
        }
    }

    private fun onDisplayDeath(target: DisplayTarget) {
        if (disposed) return
        runCatching {
            backendDeathWorker.execute {
                if (disposed) return@execute
                val binding = TaskHostBackendDeath.binding(host.state(), target) ?: return@execute
                host.onBackendDeath(binding.requestNonce, binding.backendEpoch)
                _readiness.value = adapter.readiness()
            }
        }
    }

    private fun refreshModelLocked() {
        val saved = runCatching { modelStore.load() }.getOrNull()
        val settings = saved?.settings ?: ModelSettings.DEFAULT
        _modelConfig.value = ModelConfigUi(
            endpoint = settings.endpoint,
            model = settings.model,
            hasCredential = saved != null,
            protocol = settings.protocol.wireName,
        )
        _modelProfiles.value = runCatching { modelStore.listProfiles() }.getOrDefault(emptyList())
    }

    private fun refreshConversationsLocked(
        selectFirstIfEmpty: Boolean,
        forceSelectId: String? = null,
    ) {
        val list = runCatching { conversationStore.list() }.getOrDefault(emptyList())
        _conversations.value = list
        val targetId = forceSelectId ?: _activeConversation.value?.id
        when {
            targetId != null -> {
                _activeConversation.value = runCatching { conversationStore.get(targetId) }.getOrNull()
            }
            selectFirstIfEmpty && list.isNotEmpty() -> {
                // Keep Welcome empty screen clean on fresh start; user can pick past conversations from drawer.
                _activeConversation.value = null
            }
        }
    }

    private fun refreshMemoryLocked() {
        _memory.value = runCatching { memoryStore.snapshot() }.getOrDefault(MemorySnapshot("0", emptyList()))
    }

    private fun refreshWorkspaceFilesLocked() {
        val files = runCatching {
            adapter.listWorkspaceFileSummaries().map { (path, size) -> WorkspaceFileItem(path, size) }
        }.getOrDefault(emptyList())
        _workspaceFiles.value = files
    }

    private fun refreshScheduledTasksLocked(syncAlarm: Boolean) {
        val tasks = runCatching { scheduledTaskStore.list() }.getOrDefault(emptyList())
        _scheduledTasks.value = tasks
        if (syncAlarm) {
            ScheduledTaskScheduler.syncNextAlarm(context, tasks)
        }
    }

    private fun onScheduledTasksChanged(tasks: List<ScheduledTask>) {
        _scheduledTasks.value = tasks
        ScheduledTaskScheduler.syncNextAlarm(context, tasks)
    }

    private fun refreshInboxLocked() {
        _inboxItems.value = runCatching { inboxStore.list() }.getOrDefault(emptyList())
    }

    private fun requestChatNotificationPermissionOnce(activity: Activity?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (chatPrefs.getBoolean(KEY_ASKED_NOTIFICATION_PERM, false)) return
        if (activity == null) return
        chatPrefs.edit().putBoolean(KEY_ASKED_NOTIFICATION_PERM, true).apply()
        activity.runOnUiThread {
            runCatching {
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_CHAT_NOTIFICATIONS,
                )
            }
        }
    }

    private fun seedBuildDefaultModelIfNeeded() {
        if (modelSeedPrefs.getBoolean(KEY_USER_CLEARED_MODEL, false)) return
        val endpoint = BuildConfig.POCKETRUN_DEFAULT_MODEL_ENDPOINT.trim()
        val model = BuildConfig.POCKETRUN_DEFAULT_MODEL_NAME.trim()
        val apiKey = BuildConfig.POCKETRUN_DEFAULT_MODEL_API_KEY.trim()
        if (endpoint.isEmpty() || model.isEmpty() || apiKey.isEmpty()) return
        val protocol = BuildConfig.POCKETRUN_DEFAULT_MODEL_PROTOCOL.trim().ifEmpty { "openai" }
        val targetSignature = "$endpoint|$model|$protocol"
        val lastSeeded = modelSeedPrefs.getString(KEY_LAST_SEEDED_TARGET, null)
        val existing = runCatching { modelStore.load() }.getOrNull()
        val replaceStaleLoopback = existing != null &&
            existing.settings.endpoint.startsWith("http://127.0.0.1") &&
            endpoint.startsWith("https://")
        val targetUpgraded = lastSeeded != targetSignature
        if (existing != null && !replaceStaleLoopback && !targetUpgraded) return
        runCatching {
            val parsedProtocol = ModelProtocol.fromWireName(protocol)
            val primarySettings = ModelSettings(endpoint, model, parsedProtocol)
            val lowerHost = endpoint.lowercase()
            if ((lowerHost.contains("maas.aliyuncs.com") || lowerHost.contains("dashscope.aliyuncs.com")) &&
                model == "qwen3.8-flash"
            ) {
                modelStore.saveProfile(
                    "qwen_max",
                    "通义 Qwen 3.8 Max",
                    ModelSettings(endpoint, "qwen3.8-max", parsedProtocol),
                    apiKey,
                )
            }
            modelStore.saveProfile("", "", primarySettings, apiKey)
            modelSeedPrefs.edit().putString(KEY_LAST_SEEDED_TARGET, targetSignature).apply()
        }.onFailure { error ->
            Log.w(TAG, "Skipped invalid build-time default model configuration: ${error.message}")
        }
    }

    private suspend fun <T> runSerialized(action: () -> T): T {
        val deferred = CompletableDeferred<T>()
        try {
            worker.execute {
                try {
                    check(!disposed) { "模块已关闭。" }
                    deferred.complete(action())
                } catch (error: Throwable) {
                    deferred.completeExceptionally(error)
                }
            }
        } catch (error: RejectedExecutionException) {
            deferred.completeExceptionally(error)
        }
        return deferred.await()
    }

    private fun friendlyChatError(error: Throwable): String {
        val code = error.message?.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{0,63}")) } ?: return error.message ?: "对话操作失败。"
        return when (code) {
            "MODEL_CREDENTIAL_REQUIRED" -> "请先在「设置」中保存模型地址、模型名和 API Key。"
            "CONVERSATION_STORE_CORRUPT" -> "本地对话记录不可读取，可在「设置」中重置。"
            "CONVERSATION_NOT_FOUND" -> "该对话已不存在，请刷新列表或新建对话。"
            "INVALID_CHAT_PROMPT" -> "请输入 1～2048 字节以内的有效消息。"
            else -> "对话操作失败（$code），请检查配置或稍后重试。"
        }
    }

    private fun friendlyModelError(error: Throwable): String = when (error.message) {
        "Invalid API credential." -> "API Key 格式无效（至少需要 16 位可见字符，且不能包含空格或换行）。"
        "MODEL_CREDENTIAL_REQUIRED" -> "请先粘贴有效的 API Key。"
        "Invalid model endpoint." -> "API 地址长度或格式无效。"
        "Invalid model identifier." -> "模型名称格式无效，请检查是否包含非法空格或字符。"
        "Unsupported model protocol." -> "不支持的模型协议类型。"
        "MODEL_PROFILE_LIMIT" -> "最多可保存 8 个模型配置，请先删除不再使用的配置。"
        "MODEL_PROFILE_NOT_FOUND" -> "未找到对应的模型配置，请刷新后重试。"
        "Use HTTPS, or the fixed loopback gateway in a debug build; credentials, query and fragment are forbidden." ->
            "请使用 HTTPS 接口地址。"
        else -> error.message ?: "模型配置保存失败，请检查地址、模型名和 API Key。"
    }

    override fun close() {
        disposed = true
        voiceReadAloud.close()
        AgentForegroundService.stop(context, notifyDone = false)
        chatEngine.close()
        conversationStore.close()
        memoryStore.close()
        scheduledTaskStore.close()
        inboxStore.close()
        displayDeathRegistration.close()
        backendDeathWorker.shutdownNow()
        task.close()
        if (host.state().cleanupState != CleanupState.UNPROVEN) adapter.close()
        worker.shutdown()
    }

    companion object {
        private const val TAG = "PocketRunController"
        private const val KEY_USER_CLEARED_MODEL = "user_cleared_model"
        private const val KEY_LAST_SEEDED_TARGET = "last_seeded_target"
        private const val KEY_CHAT_APPROVAL_MODE = "chat_approval_mode"
        private const val KEY_DEVELOPER_MODE = "developer_mode"
        private const val KEY_APP_CONTROL_MODE = "app_control_mode"
        private const val KEY_SHOW_CURSOR_OVERLAY = "show_cursor_overlay"
        private const val KEY_SHOW_CAPTION_OVERLAY = "show_caption_overlay"
        private const val KEY_LIVE_VOICE_PLAYBACK = "live_voice_playback"
        private const val KEY_THEME_PREF = "theme_pref"
        private const val KEY_ASKED_NOTIFICATION_PERM = "asked_notification_perm"
        private const val REQ_CHAT_NOTIFICATIONS = 10043
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
        private const val KEY_WIRELESS_DEBUGGING = "toggle_adb_wireless"
        private const val MAX_IMPORT_TEXT_BYTES = 12 * 1024

        internal fun sanitizeWorkspaceFileName(rawName: String, fallbackPrefix: String = "note"): String {
            val base = rawName.trim()
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
                .replace(Regex("_+"), "_")
                .replace("..", "_")
                .trimStart('.', '_')
                .trimEnd('.')
            if (base.isEmpty()) {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                return "${fallbackPrefix}_$stamp.md"
            }
            val dotIdx = base.lastIndexOf('.')
            val (stemRaw, extRaw) = if (dotIdx in 1 until base.lastIndex) {
                base.substring(0, dotIdx) to base.substring(dotIdx)
            } else {
                base to ".md"
            }
            val ext = if (extRaw.toByteArray(Charsets.UTF_8).size <= 12) extRaw else ".md"
            val maxStemBytes = 80 - ext.toByteArray(Charsets.UTF_8).size
            val sb = StringBuilder()
            var usedBytes = 0
            for (ch in stemRaw) {
                val chBytes = ch.toString().toByteArray(Charsets.UTF_8).size
                if (usedBytes + chBytes > maxStemBytes) break
                sb.append(ch)
                usedBytes += chBytes
            }
            val stem = sb.toString().trimEnd('.', '_')
            return if (stem.isNotEmpty()) "$stem$ext" else {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                "${fallbackPrefix}_$stamp.md"
            }
        }
    }
}
