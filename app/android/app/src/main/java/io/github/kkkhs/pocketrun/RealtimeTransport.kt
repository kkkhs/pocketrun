package io.github.kkkhs.pocketrun

import java.io.Closeable
import kotlinx.coroutines.flow.StateFlow

/**
 * Transport abstraction for PocketRun's Realtime Live Screen Assistant.
 *
 * - [MULTIMODAL_TURN]: Default universal transport working with ANY user-configured
 *   OpenAI-compatible / Anthropic vision or chat model (e.g., Qwen Omni, Gemini Flash, GPT-4o, DeepSeek).
 * - [WEBSOCKET_DUPLEX]: Reserved protocol contract for future full-duplex PCM audio WebSocket
 *   engines (OpenAI Realtime API / Qwen-Omni Realtime / Gemini Live API) without changing UI or overlays.
 */
enum class RealtimeTransportMode(val wire: String, val label: String) {
    MULTIMODAL_TURN("multimodal_turn", "通用视觉对话引擎"),
    WEBSOCKET_DUPLEX("websocket_duplex", "全双工实时音频流（预留）"),
}

data class WebSocketRealtimeConfig(
    val wsEndpoint: String,
    val model: String,
    val sampleRateHz: Int = 24_000,
    val enableAcousticEchoCanceler: Boolean = true,
)

/** Reserved PCM audio frame I/O contract for future [RealtimeTransportMode.WEBSOCKET_DUPLEX] engines. */
internal interface DuplexAudioFramePort : Closeable {
    val sampleRateHz: Int
    val aecEnabled: Boolean
    fun startCapture(onPcmFrame: (ByteArray) -> Unit): Boolean
    fun stopCapture()
    fun playPcmChunk(pcm: ByteArray): Boolean
    fun stopPlayback()
}

enum class LiveScreenPhase {
    IDLE,
    LISTENING,
    CAPTURING,
    THINKING,
    ACTING,
    WAITING_APPROVAL,
    SPEAKING,
    ERROR,
}

data class LiveScreenUiState(
    val active: Boolean = false,
    val phase: LiveScreenPhase = LiveScreenPhase.IDLE,
    val transportMode: RealtimeTransportMode = RealtimeTransportMode.MULTIMODAL_TURN,
    val stageLabel: String = "未启动",
    val captionText: String = "",
    val conversationId: String? = null,
    val continuousVoice: Boolean = true,
    val visionEnabled: Boolean = true,
    val foregroundPackage: String = "",
    val lastError: String? = null,
)

internal interface RealtimeSessionTransport : Closeable {
    val mode: RealtimeTransportMode
    val state: StateFlow<LiveScreenUiState>
    fun startSession(minimizeToHome: Boolean = true): Boolean
    fun submitPrompt(prompt: String, captureScreen: Boolean = true)
    fun triggerMicOrInterrupt()
    fun decideApproval(nonce: String, approved: Boolean)
    fun stopSession(reason: String = "用户已停止")
}

internal object LiveScreenPolicy {
    /**
     * Classifies whether a model error indicates a text-only model rejecting image inputs,
     * allowing seamless fallback to UI-tree-only live control with zero user disruption.
     */
    fun shouldFallbackToTextOnly(code: String?, message: String?): Boolean {
        if (code == "MODEL_NO_VISION") return true
        val m = message.orEmpty().lowercase()
        return m.contains("no_vision") ||
            m.contains("does not support image") ||
            m.contains("not support vision") ||
            m.contains("不支持识图") ||
            m.contains("image_url")
    }

    /** Formats a compact user-friendly action stage label for the floating caption overlay. */
    fun formatToolActionStage(toolName: String): String = when (toolName) {
        "app.open" -> "正在打开应用…"
        "app.observe" -> "正在读取当前屏幕…"
        "app.tap" -> "正在点击屏幕…"
        "app.swipe" -> "正在滑动屏幕…"
        "app.input_text" -> "正在输入文字…"
        "app.press_key" -> "正在触发系统按键…"
        "app.list_apps" -> "正在查找手机应用…"
        "web.search", "web.fetch" -> "正在联网查询…"
        "memory.remember" -> "正在记住偏好…"
        else -> "正在执行操作…"
    }

    fun formatToolActionName(toolName: String): String = when (toolName) {
        "app.open" -> "打开应用"
        "app.observe" -> "读取屏幕"
        "app.tap" -> "点击屏幕"
        "app.swipe" -> "滑动屏幕"
        "app.input_text" -> "输入文字"
        "app.press_key" -> "系统按键"
        else -> toolName
    }
}
