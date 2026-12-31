package io.github.kkkhs.pocketrun.engine.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.AgentForegroundService
import io.github.kkkhs.pocketrun.CaptionOverlayCallbacks
import io.github.kkkhs.pocketrun.CaptionOverlayState
import io.github.kkkhs.pocketrun.UiTreeSummaryFormatter
import io.github.kkkhs.pocketrun.VoiceInputSession
import io.github.kkkhs.pocketrun.VoiceReadAloudController
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import java.io.Closeable
import kotlinx.coroutines.flow.StateFlow

/** Narrow screen capture, UI tree, navigation, and disconnect port for live-screen sessions. */
internal interface LiveScreenCapturePort {
    val isConnected: Boolean
    fun activeForegroundPackage(): String
    fun captureScreenAttachment(): ChatImageAttachment?
    fun dumpUiSummary(): UiTreeSummaryFormatter.Summary?
    fun pressHome(): Boolean
    fun subscribeDisconnect(onDisconnect: () -> Unit): Closeable
}

/** Narrow floating caption overlay port for live-screen sessions. */
internal interface LiveOverlayPort {
    val showCaptionOverlay: StateFlow<Boolean>
    fun setCallbacks(callbacks: CaptionOverlayCallbacks?)
    fun updateCaption(state: CaptionOverlayState)
    fun dismissAll()
}

/** Narrow agent chat turn and approval port for live-screen sessions. */
internal interface LiveChatTurnPort {
    val chatRuntime: StateFlow<ChatRuntimeStatus>
    suspend fun sendLiveTurn(
        conversationId: String?,
        prompt: String,
        liveObservation: String,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus
    suspend fun decideApproval(nonce: String, approved: Boolean): Boolean
    suspend fun cancelTurn()
}

/** Narrow speech output (TTS) and optional direct voice recognition port for live-screen sessions. */
internal interface LiveVoiceOutputPort {
    val speakingItemId: StateFlow<String?>
    val liveVoicePlayback: StateFlow<Boolean>

    fun speak(itemId: String, text: String, onUnavailable: (String) -> Unit)
    fun stopSpeaking()

    fun hasMicPermission(): Boolean = false
    fun isDirectSpeechAvailable(): Boolean = false
    fun startListening(
        onListeningChanged: (Boolean) -> Unit,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    ) = Unit
    fun stopListening() = Unit
}

/** Narrow foreground-service and session-activity notification port for live-screen sessions. */
internal interface LiveForegroundPort {
    fun setSessionActive(active: Boolean)
    fun startLiveScreen(title: String, body: String, withMicrophone: Boolean)
    fun stopLiveScreen(notifyDone: Boolean = false)
}

internal data class LiveScreenTimings(
    val minimizeDelayMs: Long = 220L,
    val initialListenDelayMs: Long = 480L,
    val continueListenDelayMs: Long = 450L,
)

internal class BridgeLiveScreenCapturePort(
    private val bridge: AccessibilityBridge,
) : LiveScreenCapturePort {
    override val isConnected: Boolean
        get() = bridge.isConnected()

    override fun activeForegroundPackage(): String =
        bridge.current()?.activeForegroundPackage().orEmpty()

    override fun captureScreenAttachment(): ChatImageAttachment? =
        bridge.current()?.let { driver ->
            runCatching { driver.captureScreenAttachment() }.getOrNull()
        }

    override fun dumpUiSummary(): UiTreeSummaryFormatter.Summary? {
        val driver = bridge.current() ?: return null
        return runCatching {
            val tree = driver.dumpNormalizedUiTree()
            UiTreeSummaryFormatter.format(tree)
        }.getOrNull()
    }

    override fun pressHome(): Boolean =
        bridge.current()?.pressKey("HOME") == true

    override fun subscribeDisconnect(onDisconnect: () -> Unit): Closeable =
        bridge.addDisconnectListener { onDisconnect() }
}

internal class BridgeLiveOverlayPort(
    private val bridge: AccessibilityBridge,
    override val showCaptionOverlay: StateFlow<Boolean>,
) : LiveOverlayPort {
    override fun setCallbacks(callbacks: CaptionOverlayCallbacks?) {
        bridge.setCaptionCallbacks(callbacks)
    }

    override fun updateCaption(state: CaptionOverlayState) {
        bridge.updateCaptionOverlay(state)
    }

    override fun dismissAll() {
        bridge.dismissOverlays()
    }
}

internal class CoordinatorLiveChatTurnPort(
    private val chatCoordinator: ChatSessionCoordinator,
) : LiveChatTurnPort {
    override val chatRuntime: StateFlow<ChatRuntimeStatus>
        get() = chatCoordinator.chatRuntime

    override suspend fun sendLiveTurn(
        conversationId: String?,
        prompt: String,
        liveObservation: String,
        image: ChatImageAttachment?,
    ): ChatRuntimeStatus = chatCoordinator.sendLiveScreenMessage(
        conversationId = conversationId,
        prompt = prompt,
        liveObservation = liveObservation,
        image = image,
    )

    override suspend fun decideApproval(nonce: String, approved: Boolean): Boolean =
        chatCoordinator.decideApproval(nonce, approved)

    override suspend fun cancelTurn() {
        chatCoordinator.cancelChatTurn()
    }
}

internal class AndroidLiveVoiceOutputPort(
    private val context: Context,
    private val voiceReadAloud: VoiceReadAloudController,
    override val liveVoicePlayback: StateFlow<Boolean>,
) : LiveVoiceOutputPort {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var voiceSession: VoiceInputSession? = null

    override val speakingItemId: StateFlow<String?>
        get() = voiceReadAloud.speakingItemId

    override fun speak(itemId: String, text: String, onUnavailable: (String) -> Unit) {
        voiceReadAloud.toggleSpeak(itemId, text, onUnavailable)
    }

    override fun stopSpeaking() {
        voiceReadAloud.stop()
    }

    override fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    override fun isDirectSpeechAvailable(): Boolean =
        VoiceInputSession.isDirectRecognitionAvailable(context)

    override fun startListening(
        onListeningChanged: (Boolean) -> Unit,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        mainHandler.post {
            stopListeningOnMain()
            val session = VoiceInputSession(
                context = context,
                onListeningChanged = onListeningChanged,
                onPartialText = onPartial,
                onFinalText = onFinal,
                onError = onError,
            )
            voiceSession = session
            session.start()
        }
    }

    override fun stopListening() {
        mainHandler.post { stopListeningOnMain() }
    }

    private fun stopListeningOnMain() {
        voiceSession?.destroy()
        voiceSession = null
    }
}

/**
 * No-op [LiveForegroundPort] used when [io.github.kkkhs.pocketrun.core.system.ForegroundNotificationCoordinator]
 * centrally observes live-screen state and drives [AgentForegroundService].
 */
internal object NoOpLiveForegroundPort : LiveForegroundPort {
    override fun setSessionActive(active: Boolean) = Unit
    override fun startLiveScreen(title: String, body: String, withMicrophone: Boolean) = Unit
    override fun stopLiveScreen(notifyDone: Boolean) = Unit
}

internal class AndroidLiveForegroundPort(
    private val context: Context,
    private val onSessionActiveChanged: (Boolean) -> Unit = {},
) : LiveForegroundPort {
    override fun setSessionActive(active: Boolean) {
        onSessionActiveChanged(active)
    }

    override fun startLiveScreen(title: String, body: String, withMicrophone: Boolean) {
        AgentForegroundService.startLiveScreen(
            context = context,
            title = title,
            body = body,
            withMicrophone = withMicrophone,
        )
    }

    override fun stopLiveScreen(notifyDone: Boolean) {
        AgentForegroundService.stop(context, notifyDone = notifyDone)
    }
}
