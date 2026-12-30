package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import android.content.Context
import android.net.Uri
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.ImageAttachmentStore
import io.github.kkkhs.pocketrun.VoiceReadAloudController
import io.github.kkkhs.pocketrun.core.system.SystemSettingsNavigator
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Narrow chat session execution port enabling pure-JVM testing of [ChatViewModel]. */
internal interface ChatSessionPort {
    val chatRuntime: StateFlow<ChatRuntimeStatus>
    val conversations: StateFlow<List<ChatConversation>>
    val activeConversation: StateFlow<ChatConversation?>

    suspend fun createNewConversation()
    suspend fun selectConversation(conversationId: String?)
    suspend fun deleteConversation(conversationId: String)
    suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus

    suspend fun cancelChatTurn(): ChatRuntimeStatus
    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean
    fun setApprovalMode(mode: ChatApprovalMode)
}

internal class CoordinatorChatSessionPort(
    private val coordinator: ChatSessionCoordinator,
) : ChatSessionPort {
    override val chatRuntime: StateFlow<ChatRuntimeStatus> get() = coordinator.chatRuntime
    override val conversations: StateFlow<List<ChatConversation>> get() = coordinator.conversations
    override val activeConversation: StateFlow<ChatConversation?> get() = coordinator.activeConversation

    override suspend fun createNewConversation() = coordinator.createNewConversation()
    override suspend fun selectConversation(conversationId: String?) = coordinator.selectConversation(conversationId)
    override suspend fun deleteConversation(conversationId: String) = coordinator.deleteConversation(conversationId)

    override suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus = coordinator.sendChatMessage(prompt, includeMemory, activity, image)

    override suspend fun cancelChatTurn(): ChatRuntimeStatus = coordinator.cancelChatTurn()

    override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean =
        coordinator.decideApproval(requestNonce, approve)

    override fun setApprovalMode(mode: ChatApprovalMode) = coordinator.setApprovalMode(mode)
}

/** Narrow inbox/schedule port for [ChatViewModel]. */
internal interface ChatMissionPort {
    val scheduledTasks: StateFlow<List<ScheduledTask>>
    val inboxItems: StateFlow<List<AgentInboxItem>>
    suspend fun pinMessageToInbox(title: String, content: String, conversationId: String?): List<AgentInboxItem>
}

internal class RepositoryChatMissionPort(
    private val missionRepository: MissionRepository,
) : ChatMissionPort {
    override val scheduledTasks: StateFlow<List<ScheduledTask>> get() = missionRepository.scheduledTasks
    override val inboxItems: StateFlow<List<AgentInboxItem>> get() = missionRepository.inboxItems

    override suspend fun pinMessageToInbox(
        title: String,
        content: String,
        conversationId: String?,
    ): List<AgentInboxItem> = missionRepository.pinMessageToInbox(title, content, conversationId)
}

/** Narrow read-aloud port for [ChatViewModel]. */
internal interface ChatReadAloudPort {
    val speakingItemId: StateFlow<String?>
    fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit)
}

internal class VoiceChatReadAloudPort(
    private val voiceReadAloud: VoiceReadAloudController,
) : ChatReadAloudPort {
    override val speakingItemId: StateFlow<String?> get() = voiceReadAloud.speakingItemId

    override fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit) {
        voiceReadAloud.toggleSpeak(itemId, markdownText, onUnavailable)
    }
}

/** Narrow clipboard and share-sheet port for [ChatViewModel]. */
internal interface ChatSystemPort {
    fun copyToClipboard(text: String): Boolean
    fun shareText(activity: Activity?, text: String): Boolean
    fun peekClipboardSuggestion(): ClipboardSuggestion?
    fun dismissClipboardSuggestion(hash: String)
}

internal class NavigatorChatSystemPort(
    private val navigator: SystemSettingsNavigator,
) : ChatSystemPort {
    override fun copyToClipboard(text: String): Boolean = navigator.copyToClipboard(text)
    override fun shareText(activity: Activity?, text: String): Boolean = navigator.shareText(activity, text)
    override fun peekClipboardSuggestion(): ClipboardSuggestion? = navigator.peekClipboardSuggestion()
    override fun dismissClipboardSuggestion(hash: String) = navigator.dismissClipboardSuggestion(hash)
}

/** Narrow image-attachment import/camera port for [ChatViewModel]. */
internal interface ChatMediaPort {
    suspend fun importImageAttachment(uriString: String): ChatImageAttachment
    fun loadImageAttachment(localPath: String): ChatImageAttachment?
    fun createCameraCaptureUri(): String
}

internal class AndroidChatMediaPort(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ChatMediaPort {
    override suspend fun importImageAttachment(uriString: String): ChatImageAttachment = withContext(ioDispatcher) {
        ImageAttachmentStore.importFromUri(context, Uri.parse(uriString))
    }

    override fun loadImageAttachment(localPath: String): ChatImageAttachment? =
        ImageAttachmentStore.loadFromLocalPath(localPath)

    override fun createCameraCaptureUri(): String =
        ImageAttachmentStore.createCameraCaptureFileAndUri(context).second.toString()
}
