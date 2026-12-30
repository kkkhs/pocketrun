package io.github.kkkhs.pocketrun.engine.live

import io.github.kkkhs.pocketrun.DuplexAudioFramePort
import io.github.kkkhs.pocketrun.LiveScreenPhase
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.RealtimeSessionTransport
import io.github.kkkhs.pocketrun.RealtimeTransportMode
import io.github.kkkhs.pocketrun.WebSocketRealtimeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reserved [RealtimeTransportMode.WEBSOCKET_DUPLEX] transport stub aligned with [RealtimeSessionTransport].
 * Reports clear non-crashing diagnostic states when invoked prior to full-duplex WebSocket rollout
 * (OpenAI Realtime / Qwen-Omni Realtime / Gemini Live), preserving identical UI/overlay/approval contracts.
 */
internal class WebSocketDuplexTransportStub(
    private val initialConfig: WebSocketRealtimeConfig? = null,
    private val audioPort: DuplexAudioFramePort? = null,
    private val onToolCallBridge: ((name: String, args: Map<String, Any?>) -> Unit)? = null,
) : RealtimeSessionTransport {
    override val mode: RealtimeTransportMode = RealtimeTransportMode.WEBSOCKET_DUPLEX

    @Volatile private var configuredTarget: WebSocketRealtimeConfig? = initialConfig
    @Volatile private var closed = false

    private val _state = MutableStateFlow(
        LiveScreenUiState(
            active = false,
            phase = LiveScreenPhase.IDLE,
            transportMode = mode,
            stageLabel = STAGE_NOT_ENABLED,
            captionText = DEFAULT_DIAGNOSTIC,
            continuousVoice = false,
            visionEnabled = false,
            lastError = null,
        ),
    )
    override val state: StateFlow<LiveScreenUiState> = _state.asStateFlow()

    fun connect(config: WebSocketRealtimeConfig): Result<Unit> {
        configuredTarget = config
        val message = diagnosticFor("connect(${config.model}@${config.wsEndpoint})")
        publishDiagnostic(message)
        return Result.failure(UnsupportedOperationException(message))
    }

    fun sendAudioChunk(pcm: ByteArray): Boolean {
        publishDiagnostic(diagnosticFor("sendAudioChunk(${pcm.size}B)"))
        return false
    }

    fun sendScreenFrame(jpeg: ByteArray): Boolean {
        publishDiagnostic(diagnosticFor("sendScreenFrame(${jpeg.size}B)"))
        return false
    }

    fun onToolCall(name: String, args: Map<String, Any?>): Boolean {
        val bridgePresent = onToolCallBridge != null
        publishDiagnostic(
            diagnosticFor("onToolCall($name, args=${args.size}, bridgeConfigured=$bridgePresent)"),
        )
        return false
    }

    override fun startSession(minimizeToHome: Boolean): Boolean {
        publishDiagnostic(diagnosticFor("startSession(minimizeToHome=$minimizeToHome)"))
        return false
    }

    override fun submitPrompt(prompt: String, captureScreen: Boolean) {
        publishDiagnostic(diagnosticFor("submitPrompt(captureScreen=$captureScreen)"))
    }

    override fun triggerMicOrInterrupt() {
        publishDiagnostic(diagnosticFor("triggerMicOrInterrupt"))
    }

    override fun decideApproval(nonce: String, approved: Boolean) {
        publishDiagnostic(diagnosticFor("decideApproval(approved=$approved)"))
    }

    override fun stopSession(reason: String) {
        _state.value = LiveScreenUiState(
            active = false,
            phase = LiveScreenPhase.IDLE,
            transportMode = mode,
            stageLabel = reason.ifBlank { STAGE_NOT_ENABLED },
            captionText = "",
            continuousVoice = false,
            visionEnabled = false,
            lastError = null,
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { audioPort?.stopCapture() }
        runCatching { audioPort?.stopPlayback() }
        runCatching { audioPort?.close() }
        stopSession("全双工实时传输通道已关闭")
    }

    private fun publishDiagnostic(message: String) {
        _state.value = LiveScreenUiState(
            active = false,
            phase = LiveScreenPhase.ERROR,
            transportMode = mode,
            stageLabel = STAGE_NOT_ENABLED,
            captionText = message,
            continuousVoice = false,
            visionEnabled = false,
            lastError = message,
        )
    }

    private fun diagnosticFor(operation: String): String {
        val target = configuredTarget?.let { "${it.model} (${it.wsEndpoint})" } ?: "未配置端点"
        val stateSuffix = if (closed) "；传输实例已关闭" else ""
        return "全双工实时音频流（${mode.wire}）尚未启用，已拒绝 $operation [$target]$stateSuffix；当前请使用通用视觉对话引擎（${RealtimeTransportMode.MULTIMODAL_TURN.wire}）。"
    }

    companion object {
        private const val STAGE_NOT_ENABLED = "全双工实时音频流未启用"
        private const val DEFAULT_DIAGNOSTIC =
            "全双工实时音频流（websocket_duplex）为预留扩展协议，当前版本默认使用通用视觉对话引擎。"
    }
}
