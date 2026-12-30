package io.github.kkkhs.pocketrun

import android.content.Context
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.live.AndroidLiveForegroundPort
import io.github.kkkhs.pocketrun.engine.live.AndroidLiveVoiceOutputPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveOverlayPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveScreenCapturePort
import io.github.kkkhs.pocketrun.engine.live.ControllerLiveChatTurnPort
import io.github.kkkhs.pocketrun.engine.live.LiveChatTurnPort
import io.github.kkkhs.pocketrun.engine.live.LiveForegroundPort
import io.github.kkkhs.pocketrun.engine.live.LiveOverlayPort
import io.github.kkkhs.pocketrun.engine.live.LiveScreenCapturePort
import io.github.kkkhs.pocketrun.engine.live.LiveScreenTimings
import io.github.kkkhs.pocketrun.engine.live.LiveVoiceOutputPort
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hands-free Realtime Voice + Live Screen Assistant controller driven purely by 5 narrow ports
 * ([LiveScreenCapturePort], [LiveOverlayPort], [LiveChatTurnPort], [LiveVoiceOutputPort],
 * [LiveForegroundPort]) and injectable coroutine dispatchers so the full state machine can be
 * verified in pure JVM tests with zero Android framework static calls.
 */
internal class LiveVoiceScreenController(
    private val capturePort: LiveScreenCapturePort,
    private val overlayPort: LiveOverlayPort,
    private val chatTurnPort: LiveChatTurnPort,
    private val voicePort: LiveVoiceOutputPort,
    private val foregroundPort: LiveForegroundPort,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val captureDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timings: LiveScreenTimings = LiveScreenTimings(),
) : RealtimeSessionTransport {
    constructor(
        context: Context,
        agent: PocketRunController,
        bridge: AccessibilityBridge = AccessibilityBridge.processBridge,
    ) : this(
        capturePort = BridgeLiveScreenCapturePort(bridge),
        overlayPort = BridgeLiveOverlayPort(bridge, agent.showCaptionOverlay),
        chatTurnPort = ControllerLiveChatTurnPort(agent),
        voicePort = AndroidLiveVoiceOutputPort(context, agent),
        foregroundPort = AndroidLiveForegroundPort(context) { isActive ->
            agent.isLiveScreenActive = isActive
        },
    )

    override val mode: RealtimeTransportMode = RealtimeTransportMode.MULTIMODAL_TURN

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _state = MutableStateFlow(LiveScreenUiState())
    override val state: StateFlow<LiveScreenUiState> = _state.asStateFlow()

    @Volatile private var active = false
    @Volatile private var sessionConversationId: String? = null
    @Volatile private var lastPromptForVisionRetry: String? = null
    @Volatile private var visionSupportedForCurrentModel: Boolean = true
    @Volatile private var lastSpokenMessageId: String? = null
    @Volatile private var wasSpeakingLive: Boolean = false
    @Volatile private var waitingForTurnCompletion: Boolean = false

    private var homeJob: Job? = null
    private var listenScheduleJob: Job? = null
    private var captureJob: Job? = null

    private val disconnectRegistration = capturePort.subscribeDisconnect {
        if (active) {
            stopSession("无障碍服务已断开，实时看屏已自动停止")
        }
    }

    internal val overlayCallbacks: CaptionOverlayCallbacks = object : CaptionOverlayCallbacks {
        override fun onMicOrInterruptTap() {
            triggerMicOrInterrupt()
        }

        override fun onSubmitText(text: String) {
            submitPrompt(text, captureScreen = true)
        }

        override fun onAskCurrentScreen() {
            submitPrompt(
                "请帮我看看当前手机屏幕上显示了什么，用简短口语化的 2～3 句话总结重点并告诉我下一步可以做什么。",
                captureScreen = true,
            )
        }

        override fun onApprove(nonce: String, approved: Boolean) {
            decideApproval(nonce, approved)
        }

        override fun onStopSession() {
            stopSession("已停止实时看屏")
        }
    }

    init {
        scope.launch {
            chatTurnPort.chatRuntime.collect { status ->
                if (active) onChatRuntimeChanged(status)
            }
        }
        scope.launch {
            voicePort.speakingItemId.collect { speakingId ->
                if (!active) return@collect
                val nowSpeaking = speakingId == LIVE_SPEAK_ITEM_ID
                if (wasSpeakingLive && !nowSpeaking) {
                    wasSpeakingLive = false
                    if (active && !waitingForTurnCompletion) {
                        onSpeechFinished()
                    }
                } else if (nowSpeaking) {
                    wasSpeakingLive = true
                    publishState(
                        phase = LiveScreenPhase.SPEAKING,
                        stageLabel = "语音播报中…",
                        captionText = _state.value.captionText,
                    )
                }
            }
        }
    }

    override fun startSession(minimizeToHome: Boolean): Boolean {
        if (!capturePort.isConnected) return false
        cancelPendingJobs()
        active = true
        foregroundPort.setSessionActive(true)
        visionSupportedForCurrentModel = true
        lastPromptForVisionRetry = null
        lastSpokenMessageId = null
        wasSpeakingLive = false
        waitingForTurnCompletion = false
        sessionConversationId = null

        overlayPort.setCallbacks(overlayCallbacks)

        val voiceReady = voicePort.hasMicPermission() && voicePort.isDirectSpeechAvailable()

        foregroundPort.startLiveScreen(
            title = "PocketRun 实时看屏进行中",
            body = if (voiceReady) "正在聆听你的语音指令 · 点停止可随时退出" else "悬浮窗已就绪 · 点击「看当前屏」或「打字」开始",
            withMicrophone = voiceReady,
        )

        val initialHint = if (voiceReady) {
            "请直接说出你想在当前屏幕做的事…"
        } else {
            "点下方「看当前屏」总结本页，或点「打字」下达控屏指令"
        }
        publishState(
            phase = if (voiceReady) LiveScreenPhase.LISTENING else LiveScreenPhase.IDLE,
            stageLabel = if (voiceReady) "聆听中…" else "实时看屏已就绪",
            captionText = initialHint,
            continuousVoice = voiceReady,
        )

        if (minimizeToHome) {
            homeJob = scope.launch {
                if (timings.minimizeDelayMs > 0L) delay(timings.minimizeDelayMs)
                if (active) {
                    capturePort.pressHome()
                }
            }
        }
        if (voiceReady) {
            listenScheduleJob = scope.launch {
                if (timings.initialListenDelayMs > 0L) delay(timings.initialListenDelayMs)
                if (active && !waitingForTurnCompletion) startListeningInternal()
            }
        }
        return true
    }

    override fun triggerMicOrInterrupt() {
        if (!active) return
        if (voicePort.speakingItemId.value == LIVE_SPEAK_ITEM_ID || _state.value.phase == LiveScreenPhase.SPEAKING) {
            voicePort.stopSpeaking()
            wasSpeakingLive = false
        }
        if (_state.value.phase == LiveScreenPhase.LISTENING) {
            listenScheduleJob?.cancel()
            voicePort.stopListening()
            publishState(
                phase = LiveScreenPhase.IDLE,
                stageLabel = "已暂停收音",
                captionText = "点「说话」「看当前屏」或「打字」继续",
            )
            return
        }
        if (waitingForTurnCompletion) return
        if (!voicePort.hasMicPermission() || !voicePort.isDirectSpeechAvailable()) {
            publishState(
                phase = LiveScreenPhase.IDLE,
                stageLabel = "语音识别不可用",
                captionText = "当前设备未启用系统语音识别，请点「看当前屏」或「打字」继续",
            )
            return
        }
        startListeningInternal()
    }

    override fun submitPrompt(prompt: String, captureScreen: Boolean) {
        val clean = prompt.trim()
        if (!active || clean.isEmpty()) return
        listenScheduleJob?.cancel()
        captureJob?.cancel()
        voicePort.stopListening()
        voicePort.stopSpeaking()
        wasSpeakingLive = false
        waitingForTurnCompletion = true
        lastPromptForVisionRetry = clean

        publishState(
            phase = LiveScreenPhase.CAPTURING,
            stageLabel = "正在看当前屏幕…",
            captionText = "「$clean」",
        )

        captureJob = scope.launch {
            val captured = withContext(captureDispatcher) {
                if (!active) return@withContext null
                val fgPkg = capturePort.activeForegroundPackage()
                val screenshot: ChatImageAttachment? = if (captureScreen && visionSupportedForCurrentModel) {
                    runCatching { capturePort.captureScreenAttachment() }.getOrNull()
                } else {
                    null
                }
                val uiSummary = runCatching { capturePort.dumpUiSummary() }.getOrNull()
                val effectiveFg = uiSummary?.topPackage?.ifBlank { fgPkg } ?: fgPkg
                val liveObservation = buildString {
                    append("liveScreenMode=true; foregroundApp=$effectiveFg")
                    if (uiSummary != null && uiSummary.elementCount > 0) {
                        append("; liveUiNodeCount=${uiSummary.elementCount}; liveUiElements=\n")
                        append(uiSummary.text.take(3_600))
                    }
                }
                CapturedContext(effectiveFg, screenshot, liveObservation)
            } ?: return@launch

            if (!active) return@launch
            publishState(
                phase = LiveScreenPhase.THINKING,
                stageLabel = "看屏思考中…",
                captionText = "「$clean」",
                foregroundPackage = captured.foregroundPackage,
            )
            runCatching {
                chatTurnPort.sendLiveTurn(
                    conversationId = sessionConversationId,
                    prompt = clean,
                    liveObservation = captured.liveObservation,
                    image = captured.screenshot,
                )
            }.onSuccess { status ->
                sessionConversationId = status.conversationId
            }.onFailure { err ->
                waitingForTurnCompletion = false
                publishState(
                    phase = LiveScreenPhase.ERROR,
                    stageLabel = "发送失败",
                    captionText = err.message ?: "请检查模型配置后重试",
                    lastError = err.message,
                )
            }
        }
    }

    override fun decideApproval(nonce: String, approved: Boolean) {
        if (!active || nonce.isBlank()) return
        scope.launch {
            runCatching { chatTurnPort.decideApproval(nonce, approved) }
        }
    }

    override fun stopSession(reason: String) {
        if (!active) return
        active = false
        cancelPendingJobs()
        foregroundPort.setSessionActive(false)
        waitingForTurnCompletion = false
        wasSpeakingLive = false
        lastPromptForVisionRetry = null
        voicePort.stopListening()
        voicePort.stopSpeaking()
        if (chatTurnPort.chatRuntime.value.phase in setOf(
                ChatPhase.STREAMING,
                ChatPhase.TOOL_EXECUTING,
                ChatPhase.WAITING_APPROVAL,
            )
        ) {
            scope.launch { runCatching { chatTurnPort.cancelTurn() } }
        }
        overlayPort.setCallbacks(null)
        overlayPort.dismissAll()
        foregroundPort.stopLiveScreen(notifyDone = false)
        _state.value = LiveScreenUiState(
            active = false,
            phase = LiveScreenPhase.IDLE,
            transportMode = mode,
            stageLabel = reason,
            captionText = "",
            conversationId = sessionConversationId,
        )
    }

    override fun close() {
        stopSession("服务已关闭")
        disconnectRegistration.close()
        voicePort.stopListening()
        scope.cancel()
    }

    private fun cancelPendingJobs() {
        homeJob?.cancel()
        homeJob = null
        listenScheduleJob?.cancel()
        listenScheduleJob = null
        captureJob?.cancel()
        captureJob = null
    }

    private fun onChatRuntimeChanged(status: ChatRuntimeStatus) {
        if (!active) return
        if (sessionConversationId != null && status.conversationId != null && status.conversationId != sessionConversationId) {
            return
        }
        when (status.phase) {
            ChatPhase.STREAMING -> {
                val preview = status.streamingText.trim().takeLast(96).ifBlank { "正在分析当前画面…" }
                publishState(
                    phase = LiveScreenPhase.THINKING,
                    stageLabel = "回复生成中…",
                    captionText = preview,
                )
            }
            ChatPhase.TOOL_EXECUTING -> {
                val lastTool = status.activeTools.lastOrNull()?.tool.orEmpty()
                val stage = LiveScreenPolicy.formatToolActionStage(lastTool)
                val stepNum = status.activeTools.size + 1
                publishState(
                    phase = LiveScreenPhase.ACTING,
                    stageLabel = "$stage（第 $stepNum 步）",
                    captionText = status.activeTools.lastOrNull()?.summary?.take(84).orEmpty().ifBlank { "正在自动操作屏幕…" },
                )
            }
            ChatPhase.WAITING_APPROVAL -> {
                val pending = status.pendingApproval
                val friendlySummary = if (pending != null) {
                    val actionName = LiveScreenPolicy.formatToolActionName(pending.tool)
                    val detail = pending.argumentsSummary.trim()
                    if (detail.isNotEmpty()) "$actionName · $detail" else actionName
                } else {
                    null
                }
                publishState(
                    phase = LiveScreenPhase.WAITING_APPROVAL,
                    stageLabel = "等待你的确认",
                    captionText = "涉及屏幕操作，请确认后继续",
                    approvalNonce = pending?.requestNonce,
                    approvalSummary = friendlySummary,
                )
            }
            ChatPhase.COMPLETED -> {
                waitingForTurnCompletion = false
                lastPromptForVisionRetry = null
                val reply = status.streamingText.trim().ifBlank { "已完成操作。" }
                val cleanDisplay = VoiceSpeechFormatter.toSpeakableText(reply, maxChars = 140).ifBlank { reply.take(120) }
                val msgKey = "${status.conversationId}:${reply.hashCode()}"
                if (msgKey != lastSpokenMessageId) {
                    lastSpokenMessageId = msgKey
                    if (voicePort.liveVoicePlayback.value) {
                        var unavailable = false
                        voicePort.speak(LIVE_SPEAK_ITEM_ID, reply) {
                            unavailable = true
                        }
                        if (!unavailable) {
                            wasSpeakingLive = true
                            publishState(
                                phase = LiveScreenPhase.SPEAKING,
                                stageLabel = "语音播报中…",
                                captionText = cleanDisplay,
                            )
                        } else {
                            publishState(
                                phase = LiveScreenPhase.IDLE,
                                stageLabel = "已完成",
                                captionText = cleanDisplay,
                            )
                            scheduleNextListenIfContinuous()
                        }
                    } else {
                        publishState(
                            phase = LiveScreenPhase.IDLE,
                            stageLabel = "已完成",
                            captionText = cleanDisplay,
                        )
                        scheduleNextListenIfContinuous()
                    }
                }
            }
            ChatPhase.FAILED, ChatPhase.BUDGET_EXHAUSTED -> {
                val retryPrompt = lastPromptForVisionRetry
                if (visionSupportedForCurrentModel &&
                    retryPrompt != null &&
                    LiveScreenPolicy.shouldFallbackToTextOnly(status.code, status.errorMessage)
                ) {
                    visionSupportedForCurrentModel = false
                    lastPromptForVisionRetry = null
                    publishState(
                        phase = LiveScreenPhase.THINKING,
                        stageLabel = "当前模型不支持图片，自动切换纯控件模式…",
                        captionText = "「$retryPrompt」",
                        visionEnabled = false,
                    )
                    submitPrompt(retryPrompt, captureScreen = false)
                    return
                }
                waitingForTurnCompletion = false
                publishState(
                    phase = LiveScreenPhase.ERROR,
                    stageLabel = "执行未完成",
                    captionText = status.errorMessage.orEmpty().ifBlank { "请重试或检查网络连接" },
                    lastError = status.errorMessage,
                )
            }
            ChatPhase.CANCELLED -> {
                waitingForTurnCompletion = false
                publishState(
                    phase = LiveScreenPhase.IDLE,
                    stageLabel = "已取消本轮操作",
                    captionText = "点「说话」「看当前屏」或「打字」继续",
                )
            }
            else -> Unit
        }
    }

    private fun onSpeechFinished() {
        publishState(
            phase = LiveScreenPhase.IDLE,
            stageLabel = "等待下一句指令",
            captionText = _state.value.captionText,
        )
        scheduleNextListenIfContinuous()
    }

    private fun scheduleNextListenIfContinuous() {
        if (!active || !_state.value.continuousVoice) return
        if (!voicePort.hasMicPermission() || !voicePort.isDirectSpeechAvailable()) return
        listenScheduleJob?.cancel()
        listenScheduleJob = scope.launch {
            if (timings.continueListenDelayMs > 0L) delay(timings.continueListenDelayMs)
            if (active && !waitingForTurnCompletion && voicePort.speakingItemId.value != LIVE_SPEAK_ITEM_ID) {
                startListeningInternal()
            }
        }
    }

    private fun startListeningInternal() {
        if (!active) return
        voicePort.startListening(
            onListeningChanged = { listening ->
                if (active && listening) {
                    publishState(
                        phase = LiveScreenPhase.LISTENING,
                        stageLabel = "聆听中…",
                        captionText = "请说出你想让助手在当前屏幕做的事…",
                    )
                }
            },
            onPartial = { partial ->
                if (active) {
                    publishState(
                        phase = LiveScreenPhase.LISTENING,
                        stageLabel = "正在识别…",
                        captionText = "「$partial」",
                    )
                }
            },
            onFinal = { finalText ->
                if (active) {
                    submitPrompt(finalText, captureScreen = true)
                }
            },
            onError = { msg ->
                if (active && !waitingForTurnCompletion) {
                    publishState(
                        phase = LiveScreenPhase.IDLE,
                        stageLabel = "点击「说话」继续",
                        captionText = msg,
                    )
                }
            },
        )
    }

    private fun publishState(
        phase: LiveScreenPhase,
        stageLabel: String,
        captionText: String,
        continuousVoice: Boolean = _state.value.continuousVoice,
        visionEnabled: Boolean = visionSupportedForCurrentModel,
        foregroundPackage: String = _state.value.foregroundPackage,
        approvalNonce: String? = null,
        approvalSummary: String? = null,
        lastError: String? = null,
    ) {
        val next = LiveScreenUiState(
            active = active,
            phase = phase,
            transportMode = mode,
            stageLabel = stageLabel,
            captionText = captionText,
            conversationId = sessionConversationId,
            continuousVoice = continuousVoice,
            visionEnabled = visionEnabled,
            foregroundPackage = foregroundPackage,
            lastError = lastError,
        )
        _state.value = next

        val dotColor = when (phase) {
            LiveScreenPhase.LISTENING -> DOT_COLOR_RED
            LiveScreenPhase.CAPTURING, LiveScreenPhase.THINKING -> DOT_COLOR_BLUE
            LiveScreenPhase.ACTING -> DOT_COLOR_GREEN
            LiveScreenPhase.WAITING_APPROVAL -> DOT_COLOR_AMBER
            LiveScreenPhase.SPEAKING -> DOT_COLOR_PURPLE
            LiveScreenPhase.ERROR -> DOT_COLOR_RED
            LiveScreenPhase.IDLE -> DOT_COLOR_BLUE
        }

        if (active && overlayPort.showCaptionOverlay.value) {
            overlayPort.updateCaption(
                CaptionOverlayState(
                    visible = true,
                    stageLabel = stageLabel,
                    captionText = captionText,
                    dotColor = dotColor,
                    isListening = phase == LiveScreenPhase.LISTENING,
                    isSpeaking = phase == LiveScreenPhase.SPEAKING,
                    isBusy = phase in setOf(LiveScreenPhase.CAPTURING, LiveScreenPhase.THINKING, LiveScreenPhase.ACTING),
                    approvalNonce = approvalNonce,
                    approvalSummary = approvalSummary,
                ),
            )
        }
        if (active) {
            foregroundPort.startLiveScreen(
                title = "PocketRun · $stageLabel",
                body = captionText.ifBlank { "实时看屏运行中 · 点停止可随时退出" },
                withMicrophone = phase == LiveScreenPhase.LISTENING && voicePort.hasMicPermission(),
            )
        }
    }

    private data class CapturedContext(
        val foregroundPackage: String,
        val screenshot: ChatImageAttachment?,
        val liveObservation: String,
    )

    companion object {
        internal const val LIVE_SPEAK_ITEM_ID = "__live_screen_reply__"
        private const val DOT_COLOR_RED = 0xFFEF4444.toInt()
        private const val DOT_COLOR_BLUE = 0xFF3B82F6.toInt()
        private const val DOT_COLOR_GREEN = 0xFF10B981.toInt()
        private const val DOT_COLOR_AMBER = 0xFFF59E0B.toInt()
        private const val DOT_COLOR_PURPLE = 0xFF8B5CF6.toInt()
    }
}
