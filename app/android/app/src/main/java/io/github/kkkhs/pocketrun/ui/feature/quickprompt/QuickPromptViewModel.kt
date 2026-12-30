package io.github.kkkhs.pocketrun.ui.feature.quickprompt

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.ImageAttachmentStore
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.ui.feature.chat.ACTIVE_CHAT_PHASES
import io.github.kkkhs.pocketrun.ui.feature.chat.DEFAULT_CHAT_RUNTIME_STATUS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Narrow chat execution port for pure-JVM testing of [QuickPromptViewModel]. */
internal interface QuickPromptChatPort {
    val bootstrapped: StateFlow<Boolean>
    val chatRuntime: StateFlow<ChatRuntimeStatus>
    suspend fun bootstrap()
    suspend fun createNewConversation()
    suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus

    suspend fun cancelChatTurn(): ChatRuntimeStatus
    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean
}

internal class CoordinatorQuickPromptChatPort(
    private val coordinator: ChatSessionCoordinator,
) : QuickPromptChatPort {
    override val bootstrapped: StateFlow<Boolean> get() = coordinator.bootstrapped
    override val chatRuntime: StateFlow<ChatRuntimeStatus> get() = coordinator.chatRuntime
    override suspend fun bootstrap() = coordinator.bootstrap()
    override suspend fun createNewConversation() = coordinator.createNewConversation()
    override suspend fun sendChatMessage(
        prompt: String,
        includeMemory: Boolean,
        activity: Activity?,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus = coordinator.sendChatMessage(prompt, includeMemory, activity, image)

    override suspend fun cancelChatTurn(): ChatRuntimeStatus = coordinator.cancelChatTurn()
    override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean =
        coordinator.decideApproval(requestNonce, approve)
}

/** Narrow shared-image import port for [QuickPromptViewModel]. */
internal fun interface QuickPromptImageImporter {
    suspend fun importImage(uriString: String): ChatImageAttachment
}

internal class AndroidQuickPromptImageImporter(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : QuickPromptImageImporter {
    override suspend fun importImage(uriString: String): ChatImageAttachment = withContext(ioDispatcher) {
        ImageAttachmentStore.importFromUri(context, Uri.parse(uriString))
    }
}

@Immutable
internal data class QuickPromptUiState(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val chatRuntime: ChatRuntimeStatus = DEFAULT_CHAT_RUNTIME_STATUS,
    val displayReady: Boolean = false,
    val draft: String = "",
    val attachedImage: ChatImageAttachment? = null,
    val error: String? = null,
    val sentInThisPopup: Boolean = false,
) {
    val isActive: Boolean
        get() = chatRuntime.phase in ACTIVE_CHAT_PHASES

    val canSend: Boolean
        get() = draft.isNotBlank() || attachedImage != null
}

internal sealed interface QuickPromptAction {
    data class Initialize(val initialText: String, val initialImageUriString: String?) : QuickPromptAction
    data class UpdateDraft(val text: String) : QuickPromptAction
    data object RemoveAttachedImage : QuickPromptAction
    data class Send(val activity: Activity?) : QuickPromptAction
    data object CancelTurn : QuickPromptAction
    data class DecideApproval(val requestNonce: String, val approve: Boolean) : QuickPromptAction
    data class CopyCode(val text: String) : QuickPromptAction
}

internal sealed interface QuickPromptEffect {
    data object DismissKeyboard : QuickPromptEffect
}

private data class QuickPromptLocalState(
    val draft: String = "",
    val attachedImage: ChatImageAttachment? = null,
    val error: String? = null,
    val sentInThisPopup: Boolean = false,
)

/**
 * UDF ViewModel driving the floating translucent quick-prompt popup overlay.
 */
internal class QuickPromptViewModel(
    private val chatPort: QuickPromptChatPort,
    private val themePreferenceFlow: StateFlow<ThemePreference>,
    private val readinessFlow: StateFlow<AndroidHostReadiness>,
    private val imageImporter: QuickPromptImageImporter,
    private val copyToClipboard: (String) -> Boolean,
) : ViewModel() {
    private val localState = MutableStateFlow(QuickPromptLocalState())
    private var initialized = false

    private val _effects = Channel<QuickPromptEffect>(Channel.BUFFERED)
    val effects: Flow<QuickPromptEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<QuickPromptUiState> = combine(
        themePreferenceFlow,
        chatPort.chatRuntime,
        readinessFlow,
        localState,
    ) { theme, status, readiness, local ->
        QuickPromptUiState(
            themePreference = theme,
            chatRuntime = status,
            displayReady = readiness.displayReady,
            draft = local.draft,
            attachedImage = local.attachedImage,
            error = local.error,
            sentInThisPopup = local.sentInThisPopup,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = QuickPromptUiState(
            themePreference = themePreferenceFlow.value,
            chatRuntime = chatPort.chatRuntime.value,
            displayReady = readinessFlow.value.displayReady,
        ),
    )

    fun onAction(action: QuickPromptAction) {
        when (action) {
            is QuickPromptAction.Initialize -> initialize(action.initialText, action.initialImageUriString)
            is QuickPromptAction.UpdateDraft -> localState.update { it.copy(draft = action.text) }
            QuickPromptAction.RemoveAttachedImage -> localState.update { it.copy(attachedImage = null) }
            is QuickPromptAction.Send -> send(action.activity)
            QuickPromptAction.CancelTurn -> {
                viewModelScope.launch {
                    runCatching { chatPort.cancelChatTurn() }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }
            is QuickPromptAction.DecideApproval -> {
                viewModelScope.launch {
                    runCatching { chatPort.decideApproval(action.requestNonce, action.approve) }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }
            is QuickPromptAction.CopyCode -> {
                copyToClipboard(action.text)
            }
        }
    }

    private fun initialize(initialText: String, initialImageUriString: String?) {
        if (initialized) return
        initialized = true
        if (initialText.isNotEmpty()) {
            localState.update { it.copy(draft = initialText) }
        }
        viewModelScope.launch {
            if (!chatPort.bootstrapped.value) {
                runCatching { chatPort.bootstrap() }
                    .onFailure { if (it is CancellationException) throw it }
            }
            if (!initialImageUriString.isNullOrBlank()) {
                runCatching { imageImporter.importImage(initialImageUriString) }
                    .onSuccess { attachment -> localState.update { it.copy(attachedImage = attachment) } }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        localState.update { it.copy(error = err.message ?: "无法读取分享的图片。") }
                    }
            }
        }
    }

    private fun send(activity: Activity?) {
        val current = localState.value
        val clean = current.draft.trim()
        val img = current.attachedImage
        if ((clean.isEmpty() && img == null) || uiState.value.isActive) return
        localState.update {
            it.copy(
                draft = "",
                attachedImage = null,
                error = null,
                sentInThisPopup = true,
            )
        }
        _effects.trySend(QuickPromptEffect.DismissKeyboard)
        viewModelScope.launch {
            runCatching {
                chatPort.createNewConversation()
                chatPort.sendChatMessage(
                    prompt = clean,
                    includeMemory = true,
                    activity = activity,
                    image = img,
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                localState.update {
                    it.copy(
                        error = err.message ?: "发送失败。",
                        draft = clean,
                        attachedImage = img,
                    )
                }
            }
        }
    }
}
