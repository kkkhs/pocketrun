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
import android.provider.Settings
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.AndroidTaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.AppUiDecision
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatEngine
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.CleanupState
import io.github.kkkhs.pocketrun.taskhost.ConversationStore
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.HostBusyException
import io.github.kkkhs.pocketrun.taskhost.MemoryCodec
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.MemoryStore
import io.github.kkkhs.pocketrun.taskhost.ModelCredentialStore
import io.github.kkkhs.pocketrun.taskhost.ModelMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ModelTransports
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
    private val adapter = AndroidTaskCapabilities(context)
    private val host = TaskHost(adapter, approvalTtlMillis = 120_000L)
    private val task = SingleTaskContext(host)
    private val modelStore = ModelCredentialStore(context)
    private val modelSeedPrefs = context.getSharedPreferences("pocketrun_model_seed", Context.MODE_PRIVATE)
    private val chatPrefs = context.getSharedPreferences("pocketrun_chat_prefs", Context.MODE_PRIVATE)
    private val memoryStore = MemoryStore(context)
    private val conversationStore = ConversationStore(context)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-Controller") }
    private val backendDeathWorker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-BackendDeath") }
    @Volatile private var disposed = false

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
        ChatApprovalMode.fromWireName(chatPrefs.getString(KEY_CHAT_APPROVAL_MODE, null)),
    )
    val approvalMode: StateFlow<ChatApprovalMode> = _approvalMode.asStateFlow()

    private val _memory = MutableStateFlow(MemorySnapshot(revision = "0", notes = emptyList()))
    val memory: StateFlow<MemorySnapshot> = _memory.asStateFlow()

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileItem>> = _workspaceFiles.asStateFlow()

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

    private val _bootstrapped = MutableStateFlow(false)
    val bootstrapped: StateFlow<Boolean> = _bootstrapped.asStateFlow()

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
        _readiness.value = adapter.readiness()
        _chatRuntime.value = chatEngine.state()
        _bootstrapped.value = true
    }

    suspend fun refreshAll() = runSerialized {
        refreshModelLocked()
        refreshConversationsLocked(selectFirstIfEmpty = false)
        refreshMemoryLocked()
        refreshWorkspaceFilesLocked()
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
    ): ChatRuntimeStatus = runSerialized {
        check(!disposed) { "对话模块已关闭。" }
        check(Build.VERSION.SDK_INT >= 26) { "需要 Android 8.0 及以上系统。" }
        seedBuildDefaultModelIfNeeded()
        requestChatNotificationPermissionOnce(activity)
        val credential = modelStore.load()
            ?: throw IllegalStateException("请先在「设置」中保存模型地址、模型名和 API Key。")
        val memorySelection = if (includeMemory) {
            val snap = memoryStore.snapshot()
            if (snap.notes.isNotEmpty()) {
                MemoryCodec.select(snap, snap.notes.take(MemoryCodec.MAX_SELECTED).map { it.id })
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
        val observation = "localDateTime=$localClock [$timeZone]; androidReady=true; workspaceReady=true; workspaceFiles=[$workspaceSummary]; " +
            "linuxReady=${ready.linuxReady} (autoPreparesOnFirstRun=true); " +
            "displayReady=${ready.displayReady}; displayId=${ready.displayId}; displayEpoch=${ready.displayEpoch}" +
            "$appStoreHint; approvalMode=${chatEngine.approvalMode().wireName}"
        val source = ModelTransports.create(credential, ModelMode.CHAT)
        val requestedId = _activeConversation.value?.id
        try {
            val status = chatEngine.send(requestedId, prompt, source, observation, memorySelection)
            _chatRuntime.value = status
            refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
            status
        } catch (error: HostBusyException) {
            source.close()
            throw IllegalStateException("当前已有任务正在执行，请等待完成或先取消。")
        } catch (error: Exception) {
            source.close()
            throw IllegalStateException(friendlyChatError(error))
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

    fun copyToClipboard(text: String): Boolean = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("PocketRun", text.take(32_768)))
        true
    }.getOrDefault(false)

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
            runCatching {
                worker.execute {
                    if (disposed) return@execute
                    refreshConversationsLocked(selectFirstIfEmpty = false, forceSelectId = status.conversationId)
                    refreshWorkspaceFilesLocked()
                }
            }
        }
    }

    private fun onChatLifecycleChange(phase: ChatPhase, detail: String?, stepsCount: Int) {
        val isBackground = !MainActivity.isInForeground && !QuickPromptActivity.isInForeground
        when (phase) {
            ChatPhase.STREAMING -> {
                val body = if (stepsCount > 0) "已完成 $stepsCount 步，正在整理回复…" else "正在思考并生成回复…"
                AgentForegroundService.update(context, "PocketRun 正在运行", body, steps = stepsCount)
            }
            ChatPhase.TOOL_EXECUTING -> {
                val action = when {
                    detail?.startsWith("app.") == true -> "正在手机分身中操作应用…"
                    detail?.startsWith("workspace.") == true -> "正在处理你的文件…"
                    detail?.startsWith("linux.") == true -> "正在执行本机任务…"
                    else -> "正在执行第 ${stepsCount + 1} 步操作…"
                }
                AgentForegroundService.update(context, "PocketRun 正在运行", action, steps = stepsCount)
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
                val preview = detail?.replace('\n', ' ')?.trim()?.take(80).orEmpty()
                AgentForegroundService.stop(
                    context,
                    notifyDone = isBackground,
                    title = "PocketRun 任务已完成",
                    body = preview.ifBlank { "点击查看回复详情" },
                )
            }
            ChatPhase.FAILED, ChatPhase.BUDGET_EXHAUSTED -> {
                AgentForegroundService.stop(
                    context,
                    notifyDone = isBackground,
                    title = "任务已暂停",
                    body = detail?.take(60).orEmpty().ifBlank { "点击返回查看原因" },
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
        "MODEL_CREDENTIAL_REQUIRED" -> "首次保存请先粘贴有效的 API Key。"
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
        AgentForegroundService.stop(context, notifyDone = false)
        chatEngine.close()
        conversationStore.close()
        memoryStore.close()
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
        private const val KEY_THEME_PREF = "theme_pref"
        private const val KEY_ASKED_NOTIFICATION_PERM = "asked_notification_perm"
        private const val REQ_CHAT_NOTIFICATIONS = 10043
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
        private const val KEY_WIRELESS_DEBUGGING = "toggle_adb_wireless"
    }
}
