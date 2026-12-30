package io.github.kkkhs.pocketrun

import android.app.Activity
import android.content.Context
import android.net.Uri
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.core.system.SystemSettingsNavigator
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.domain.mission.ScheduledTaskRunner
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.domain.readiness.HostReadinessRepository
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceFileNameSanitizer
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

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
 * Thin compatibility facade forwarding legacy UI calls to domain repositories and coordinators
 * assembled in [io.github.kkkhs.pocketrun.di.AppContainer]. Removed in Phase 4 once Compose screens
 * migrate directly to ViewModels.
 */
internal class PocketRunController(
    private val context: Context,
    private val chatCoordinator: ChatSessionCoordinator,
    private val modelRepository: ModelConfigRepository,
    private val memoryRepository: MemoryRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val missionRepository: MissionRepository,
    private val scheduledTaskRunner: ScheduledTaskRunner,
    private val readinessRepository: HostReadinessRepository,
    private val preferences: AppPreferencesRepository,
    private val accessibilityBridge: AccessibilityBridge,
    private val systemNavigator: SystemSettingsNavigator,
    private val voiceReadAloud: VoiceReadAloudController,
) : Closeable {
    val chatRuntime: StateFlow<ChatRuntimeStatus> get() = chatCoordinator.chatRuntime
    val conversations: StateFlow<List<ChatConversation>> get() = chatCoordinator.conversations
    val activeConversation: StateFlow<ChatConversation?> get() = chatCoordinator.activeConversation
    val bootstrapped: StateFlow<Boolean> get() = chatCoordinator.bootstrapped

    val modelConfig: StateFlow<ModelConfigUi> get() = modelRepository.modelConfig
    val modelProfiles: StateFlow<List<ModelProfileSummary>> get() = modelRepository.modelProfiles

    val memory: StateFlow<MemorySnapshot> get() = memoryRepository.memory
    val workspaceFiles: StateFlow<List<WorkspaceFileItem>> get() = workspaceRepository.workspaceFiles
    val scheduledTasks: StateFlow<List<ScheduledTask>> get() = missionRepository.scheduledTasks
    val inboxItems: StateFlow<List<AgentInboxItem>> get() = missionRepository.inboxItems
    val readiness: StateFlow<AndroidHostReadiness> get() = readinessRepository.readiness

    val accessibilityState: StateFlow<AccessibilityServiceState> get() = accessibilityBridge.state
    val approvalMode: StateFlow<ChatApprovalMode> get() = preferences.approvalMode
    val themePreference: StateFlow<ThemePreference> get() = preferences.themePreference
    val developerMode: StateFlow<Boolean> get() = preferences.developerMode
    val appControlMode: StateFlow<AppControlMode> get() = preferences.appControlMode
    val showCursorOverlay: StateFlow<Boolean> get() = preferences.showCursorOverlay
    val showCaptionOverlay: StateFlow<Boolean> get() = preferences.showCaptionOverlay
    val liveVoicePlayback: StateFlow<Boolean> get() = preferences.liveVoicePlayback
    val speakingItemId: StateFlow<String?> get() = voiceReadAloud.speakingItemId

    fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit = {}) =
        voiceReadAloud.toggleSpeak(itemId, markdownText, onUnavailable)

    fun stopSpeaking() = voiceReadAloud.stop()

    suspend fun bootstrap() = chatCoordinator.bootstrap()
    suspend fun refreshAll() = chatCoordinator.refreshAll()
    suspend fun refreshReadiness(): AndroidHostReadiness = readinessRepository.refresh()
    suspend fun prepareLinuxEnvironment(): AndroidHostReadiness = readinessRepository.prepareLinuxEnvironment()

    suspend fun selectConversation(conversationId: String?) = chatCoordinator.selectConversation(conversationId)
    suspend fun createNewConversation() = chatCoordinator.createNewConversation()
    suspend fun deleteConversation(conversationId: String) = chatCoordinator.deleteConversation(conversationId)
    suspend fun resetConversations() = chatCoordinator.resetConversations()

    suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = chatCoordinator.sendChatMessage(prompt, includeMemory, activity, image)

    suspend fun sendLiveScreenMessage(
        conversationId: String?,
        prompt: String,
        liveObservation: String,
        image: ChatImageAttachment? = null,
    ): ChatRuntimeStatus = chatCoordinator.sendLiveScreenMessage(conversationId, prompt, liveObservation, image)

    suspend fun cancelChatTurn(): ChatRuntimeStatus = chatCoordinator.cancelChatTurn()
    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean =
        chatCoordinator.decideApproval(requestNonce, approve)

    suspend fun importImageAttachment(uri: Uri): ChatImageAttachment = withContext(Dispatchers.IO) {
        ImageAttachmentStore.importFromUri(context, uri)
    }

    fun loadImageAttachment(localPath: String): ChatImageAttachment? =
        ImageAttachmentStore.loadFromLocalPath(localPath)

    fun createCameraCaptureFileAndUri(): Pair<File, Uri> =
        ImageAttachmentStore.createCameraCaptureFileAndUri(context)

    suspend fun createScheduledTask(
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask = missionRepository.createScheduledTask(title, prompt, scheduleKind, hour, minute, intervalHours)

    suspend fun toggleScheduledTask(taskId: String, enabled: Boolean): List<ScheduledTask> =
        missionRepository.toggleScheduledTask(taskId, enabled)

    suspend fun updateScheduledTask(
        taskId: String,
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask =
        missionRepository.updateScheduledTask(taskId, title, prompt, scheduleKind, hour, minute, intervalHours)

    suspend fun deleteScheduledTask(taskId: String): List<ScheduledTask> =
        missionRepository.deleteScheduledTask(taskId)

    suspend fun pinMessageToInbox(title: String, content: String, conversationId: String?): List<AgentInboxItem> =
        missionRepository.pinMessageToInbox(title, content, conversationId)

    suspend fun markInboxItemStatus(itemId: String, status: InboxItemStatus): List<AgentInboxItem> =
        missionRepository.markInboxItemStatus(itemId, status)

    suspend fun markAllInboxRead(): List<AgentInboxItem> = missionRepository.markAllInboxRead()
    suspend fun deleteInboxItem(itemId: String): List<AgentInboxItem> = missionRepository.deleteInboxItem(itemId)
    suspend fun clearDoneInboxItems(): List<AgentInboxItem> = missionRepository.clearDoneInboxItems()

    suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String =
        scheduledTaskRunner.runScheduledTaskNow(taskId, activity)

    suspend fun runDueScheduledTasks(triggerTaskId: String?) =
        scheduledTaskRunner.runDueScheduledTasks(triggerTaskId)

    fun setApprovalMode(mode: ChatApprovalMode) = chatCoordinator.setApprovalMode(mode)
    fun setThemePreference(pref: ThemePreference) = preferences.setThemePreference(pref)
    fun setDeveloperMode(enabled: Boolean) = preferences.setDeveloperMode(enabled)
    fun setAppControlMode(mode: AppControlMode) = preferences.setAppControlMode(mode)
    fun setShowCursorOverlay(enabled: Boolean) = preferences.setShowCursorOverlay(enabled)
    fun setShowCaptionOverlay(enabled: Boolean) = preferences.setShowCaptionOverlay(enabled)
    fun setLiveVoicePlayback(enabled: Boolean) = preferences.setLiveVoicePlayback(enabled)

    fun openAccessibilitySettings(): Boolean = systemNavigator.openAccessibilitySettings()
    fun copyToClipboard(text: String): Boolean = systemNavigator.copyToClipboard(text)
    fun shareText(activity: Activity?, text: String): Boolean = systemNavigator.shareText(activity, text)
    fun peekClipboardSuggestion(): ClipboardSuggestion? = systemNavigator.peekClipboardSuggestion()
    fun dismissClipboardSuggestion(hash: String) = systemNavigator.dismissClipboardSuggestion(hash)
    fun openWirelessDebuggingSettings(): Boolean = systemNavigator.openWirelessDebuggingSettings()
    fun exitSplitScreenIfNeeded(activity: Activity?): Boolean = systemNavigator.exitSplitScreenIfNeeded(activity)

    suspend fun saveModelProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ) = modelRepository.saveProfile(id, name, endpoint, model, apiKey, protocol)

    suspend fun testModelConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long = modelRepository.testConnection(endpoint, model, apiKey, protocol)

    suspend fun activateModelProfile(id: String) = modelRepository.activateProfile(id)
    suspend fun deleteModelProfile(id: String) = modelRepository.deleteProfile(id)

    suspend fun saveMemoryNote(noteId: String, text: String) {
        memoryRepository.saveNote(noteId, text)
    }

    suspend fun deleteMemoryNote(noteId: String) {
        memoryRepository.deleteNote(noteId)
    }

    suspend fun clearMemory() {
        memoryRepository.clear()
    }

    suspend fun refreshWorkspaceFiles(): List<WorkspaceFileItem> = workspaceRepository.refresh()
    suspend fun readWorkspaceFile(relativePath: String): WorkspaceFileContentUi =
        workspaceRepository.readFile(relativePath)

    suspend fun writeWorkspaceFile(relativePath: String, content: String): WorkspaceFileContentUi =
        workspaceRepository.writeFile(relativePath, content)

    suspend fun deleteWorkspaceFile(relativePath: String) = workspaceRepository.deleteFile(relativePath)
    suspend fun importTextDocument(uri: Uri): WorkspaceFileContentUi = workspaceRepository.importTextDocument(uri)

    override fun close() = Unit

    companion object {
        internal fun sanitizeWorkspaceFileName(rawName: String, fallbackPrefix: String = "note"): String =
            WorkspaceFileNameSanitizer.sanitize(rawName, fallbackPrefix)
    }
}
