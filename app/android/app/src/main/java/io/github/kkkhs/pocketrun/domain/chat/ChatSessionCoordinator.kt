package io.github.kkkhs.pocketrun.domain.chat

import android.app.Activity
import android.os.Build
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.domain.mission.ScheduledChatExecutor
import io.github.kkkhs.pocketrun.domain.mission.ScheduledTaskRunner
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.domain.readiness.HostReadinessRepository
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.taskhost.AppUiDecision
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatEngine
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.CleanupState
import io.github.kkkhs.pocketrun.taskhost.ConversationRepository
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.HostBusyException
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelMode
import io.github.kkkhs.pocketrun.taskhost.ModelTransport
import io.github.kkkhs.pocketrun.taskhost.ModelTransports
import io.github.kkkhs.pocketrun.taskhost.SingleTaskContext
import io.github.kkkhs.pocketrun.taskhost.TaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.TaskHost
import io.github.kkkhs.pocketrun.taskhost.TaskHostBackendDeath
import java.io.Closeable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Domain coordinator owning [TaskHost], [SingleTaskContext], and [ChatEngine],
 * managing conversations, active streaming turns, tool approval decisions,
 * backend death invalidation, and 200-step continuation turns.
 */
internal class ChatSessionCoordinator(
    capabilities: TaskCapabilities,
    private val conversationStore: ConversationRepository,
    private val modelRepository: ModelConfigRepository,
    private val memoryRepository: MemoryRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val missionRepository: MissionRepository,
    private val readinessRepository: HostReadinessRepository,
    private val preferences: AppPreferencesRepository,
    private val inForeground: StateFlow<Boolean>,
    private val foregroundPackageProvider: () -> String = { "" },
    private val appStoreHintProvider: () -> String? = { null },
    private val requestNotificationPermission: (Activity?) -> Unit = {},
    private val transportFactory: (ModelCredential, ModelMode) -> ModelTransport = ModelTransports::create,
    private val apiLevelProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val onCloseCapabilities: () -> Unit = {},
    approvalTtlMillis: Long = 120_000L,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ScheduledChatExecutor, Closeable {
    private val host = TaskHost(capabilities, approvalTtlMillis = approvalTtlMillis)
    private val task = SingleTaskContext(host)
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutex = Mutex()
    private val listenersStarted = AtomicBoolean(false)

    @Volatile private var disposed = false
    @Volatile private var scheduledTaskRunner: ScheduledTaskRunner? = null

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

    private val _bootstrapped = MutableStateFlow(false)
    val bootstrapped: StateFlow<Boolean> = _bootstrapped.asStateFlow()

    private val _activeToolHint = MutableStateFlow<String?>(null)
    val activeToolHint: StateFlow<String?> = _activeToolHint.asStateFlow()

    private val chatEngine = ChatEngine(
        task = task,
        store = conversationStore,
        approveByPolicy = { nonce -> host.onAppUiDecision(nonce, AppUiDecision.APPROVE) },
        onLifecycleChange = ::onChatLifecycleChange,
        onStateChange = ::onChatStateChange,
    ).apply {
        setApprovalMode(preferences.approvalMode.value)
    }

    fun attachScheduledTaskRunner(runner: ScheduledTaskRunner) {
        scheduledTaskRunner = runner
    }

    fun startListeners(deathEvents: SharedFlow<DisplayTarget>) {
        if (!listenersStarted.compareAndSet(false, true)) return
        scope.launch {
            deathEvents.collect { target ->
                onDisplayDeath(target)
            }
        }
        scope.launch {
            preferences.approvalMode.collect { mode ->
                chatEngine.setApprovalMode(mode)
            }
        }
    }

    fun <T> withoutActiveTask(action: () -> T): T = task.withoutActiveTask(action)

    override fun isTurnActive(): Boolean = chatEngine.isActive()

    override fun currentApprovalMode(): ChatApprovalMode = chatEngine.approvalMode()

    override fun overrideEngineApprovalMode(mode: ChatApprovalMode) {
        chatEngine.setApprovalMode(mode)
    }

    fun setApprovalMode(mode: ChatApprovalMode) {
        preferences.setApprovalMode(mode)
        chatEngine.setApprovalMode(mode)
    }

    fun cancelActiveTurnSync(reason: String) {
        if (!disposed) {
            chatEngine.cancel(reason)
        }
    }

    suspend fun bootstrap() = withContext(ioDispatcher) {
        modelRepository.seedIfNeeded()
        modelRepository.refresh()
        mutex.withLock {
            checkOpen()
            refreshConversationsLocked(selectFirstIfEmpty = true)
        }
        memoryRepository.refresh()
        workspaceRepository.refresh()
        missionRepository.refreshScheduledTasks(syncAlarm = true)
        missionRepository.refreshInbox()
        readinessRepository.refresh()
        _chatRuntime.value = chatEngine.state()
        _bootstrapped.value = true
    }

    suspend fun refreshAll() = withContext(ioDispatcher) {
        modelRepository.refresh()
        mutex.withLock {
            checkOpen()
            refreshConversationsLocked(selectFirstIfEmpty = false)
        }
        memoryRepository.refresh()
        workspaceRepository.refresh()
        missionRepository.refreshScheduledTasks(syncAlarm = false)
        missionRepository.refreshInbox()
        readinessRepository.refresh()
    }

    suspend fun selectConversation(conversationId: String?) = withContext(ioDispatcher) {
        val targetId = conversationId?.takeIf { it.isNotBlank() }
        if (targetId == null) {
            mutex.withLock {
                checkOpen()
                _activeConversation.value = null
            }
            return@withContext
        }
        mutex.withLock {
            checkOpen()
            _activeConversation.value = conversationStore.get(targetId)
        }
        missionRepository.markConversationRead(targetId)
    }

    suspend fun createNewConversation() = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            _activeConversation.value = null
            refreshConversationsLocked(selectFirstIfEmpty = false)
        }
    }

    override suspend fun createScheduledConversation(title: String): ChatConversation = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            val created = conversationStore.create(title)
            refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = created.id)
            created
        }
    }

    suspend fun deleteConversation(conversationId: String) = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            if (chatEngine.state().conversationId == conversationId && chatEngine.isActive()) {
                chatEngine.cancel("CONVERSATION_DELETED")
            }
            val remaining = conversationStore.delete(conversationId)
            _conversations.value = remaining
            if (_activeConversation.value?.id == conversationId) {
                _activeConversation.value = null
            }
        }
    }

    suspend fun resetConversations() = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            chatEngine.cancel("CONVERSATION_RESET")
            _conversations.value = conversationStore.resetUnreadable()
            _activeConversation.value = null
        }
    }

    suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = withContext(ioDispatcher) {
        mutex.withLock {
            sendChatMessageLocked(
                requestedConversationId = _activeConversation.value?.id,
                prompt = prompt,
                includeMemory = includeMemory,
                activity = activity,
                image = image,
            )
        }
    }

    suspend fun sendLiveScreenMessage(
        conversationId: String?,
        prompt: String,
        liveObservation: String,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = withContext(ioDispatcher) {
        mutex.withLock {
            sendChatMessageLocked(
                requestedConversationId = conversationId,
                prompt = prompt,
                includeMemory = true,
                activity = null,
                image = image,
                extraObservation = liveObservation,
            )
        }
    }

    override suspend fun sendScheduledTurn(
        conversationId: String,
        prompt: String,
        activity: Activity?,
    ): ChatRuntimeStatus = withContext(ioDispatcher) {
        mutex.withLock {
            sendChatMessageLocked(
                requestedConversationId = conversationId,
                prompt = prompt,
                includeMemory = true,
                activity = activity,
                image = null,
            )
        }
    }

    suspend fun cancelChatTurn(): ChatRuntimeStatus = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            val status = chatEngine.cancel()
            _chatRuntime.value = status
            refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
            status
        }
    }

    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            checkOpen()
            val decision = if (approve) AppUiDecision.APPROVE else AppUiDecision.REJECT
            val accepted = host.onAppUiDecision(requestNonce, decision)
            if (!accepted) throw IllegalStateException("该审批已过期或已被处理。")
            true
        }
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
        check(apiLevelProvider() >= 26) { "需要 Android 8.0 及以上系统。" }
        requestNotificationPermission(activity)
        val credential = modelRepository.loadActiveCredential()
            ?: throw IllegalStateException("请先在「设置」中保存模型地址、模型名和 API Key。")
        val memorySelection = memoryRepository.selectForPrompt(includeMemory)
        val ready = readinessRepository.snapshotNow()
        val workspaceSummary = workspaceRepository.summaryForPrompt(limit = 20)
        val appStoreHint = if (ready.displayReady) {
            appStoreHintProvider()?.let { "; appStore=$it" }.orEmpty()
        } else {
            ""
        }
        val localClock = SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", Locale.CHINA).format(Date())
        val timeZone = TimeZone.getDefault().id
        val enabledTasks = missionRepository.enabledTaskCount()
        val activeEngine = ready.activeEngine.wireName
        val fgApp = foregroundPackageProvider()
        val fgHint = if (fgApp.isNotBlank()) "; foregroundApp=$fgApp" else ""
        val extraHint = if (extraObservation.isNotBlank()) "; $extraObservation" else ""
        val observation = "localDateTime=$localClock [$timeZone]; webSearchReady=true; scheduledTasksEnabled=$enabledTasks; " +
            "androidReady=true; workspaceReady=true; workspaceFiles=[$workspaceSummary]; " +
            "linuxReady=${ready.linuxReady} (autoPreparesOnFirstRun=true); " +
            "controlMode=$activeEngine; displayReady=${ready.displayReady}; displayId=${ready.displayId}; displayEpoch=${ready.displayEpoch}" +
            "$appStoreHint$fgHint; approvalMode=${chatEngine.approvalMode().wireName}$extraHint"
        val source = transportFactory(credential, ModelMode.CHAT)
        try {
            val status = chatEngine.send(requestedConversationId, prompt, source, observation, memorySelection, image)
            _chatRuntime.value = status
            refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
            return status
        } catch (_: HostBusyException) {
            source.close()
            throw IllegalStateException("当前已有任务正在执行，请等待完成或先取消。")
        } catch (error: Exception) {
            source.close()
            throw IllegalStateException(ChatErrorFormatter.friendlyChatError(error))
        }
    }

    private fun onChatLifecycleChange(phase: ChatPhase, detail: String?, stepsCount: Int) {
        _activeToolHint.value = if (phase == ChatPhase.TOOL_EXECUTING) detail else null
    }

    private fun onChatStateChange(status: ChatRuntimeStatus) {
        _chatRuntime.value = status
        if (status.phase in TERMINAL_PHASES) {
            scope.launch {
                if (disposed) return@launch
                val conv = mutex.withLock {
                    if (disposed) return@launch
                    refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
                    status.conversationId?.let { runCatching { conversationStore.get(it) }.getOrNull() }
                }
                runCatching { workspaceRepository.refresh() }
                val handledByScheduled = scheduledTaskRunner?.onChatTurnSettled(status, conv) == true
                if (!handledByScheduled && status.phase == ChatPhase.COMPLETED && conv != null) {
                    val lastAssistant = conv.messages.lastOrNull { it.role == "assistant" }
                    if (lastAssistant != null) {
                        val isBackground = !inForeground.value
                        missionRepository.recordCompletedChatToInbox(conv, lastAssistant, isBackground)
                    }
                }
            }
        }
    }

    internal fun onDisplayDeath(target: DisplayTarget) {
        if (disposed) return
        val binding = TaskHostBackendDeath.binding(host.state(), target) ?: return
        host.onBackendDeath(binding.requestNonce, binding.backendEpoch)
        readinessRepository.snapshotNow()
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

    private fun checkOpen() {
        check(!disposed) { "模块已关闭。" }
    }

    override fun close() {
        disposed = true
        scope.cancel()
        runCatching { chatEngine.close() }
        runCatching { conversationStore.close() }
        runCatching { task.close() }
        if (host.state().cleanupState != CleanupState.UNPROVEN) {
            runCatching { onCloseCapabilities() }
        }
    }

    companion object {
        private val TERMINAL_PHASES = setOf(
            ChatPhase.COMPLETED,
            ChatPhase.CANCELLED,
            ChatPhase.FAILED,
            ChatPhase.BUDGET_EXHAUSTED,
        )
    }
}
