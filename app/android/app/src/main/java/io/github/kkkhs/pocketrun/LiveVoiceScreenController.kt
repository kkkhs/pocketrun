package io.github.kkkhs.pocketrun

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Hands-free Realtime Voice + Live Screen Assistant controller built cleanly on top of:
 * - PocketRunAccessibilityService (live screen capture + UI tree + gestures + zero-permission overlays)
 * - PocketRunController / ChatEngine (any configured multimodal or chat LLM)
 * - VoiceInputSession (SpeechRecognizer) + VoiceReadAloudController (TTS with barge-in)
 * - AgentForegroundService (persistent status-bar live capsule with chronometer & 1-tap Stop)
 */
internal class LiveVoiceScreenController(
    private val context: Context,
    private val agent: PocketRunController,
) : RealtimeSessionTransport {
    override val mode: RealtimeTransportMode = RealtimeTransportMode.MULTIMODAL_TURN

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val captureExecutor = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-LiveCapture") }

    private val _state = MutableStateFlow(LiveScreenUiState())
    override val state: StateFlow<LiveScreenUiState> = _state.asStateFlow()

    @Volatile private var active = false
    @Volatile private var sessionConversationId: String? = null
    @Volatile private var lastPromptForVisionRetry: String? = null
    @Volatile private var visionSupportedForCurrentModel: Boolean = true
    @Volatile private var lastSpokenMessageId: String? = null
    @Volatile private var wasSpeakingLive: Boolean = false
    @Volatile private var waitingForTurnCompletion: Boolean = false

    private var voiceSession: VoiceInputSession? = null
    private val unregisterDisconnect = PocketRunAccessibilityService.addDisconnectListener {
        if (active) {
            stopSession("无障碍服务已断开，实时看屏已自动停止")
        }
    }

    private val overlayCallbacks = object : CaptionOverlayCallbacks {
        override fun onMicOrInterruptTap() {
            triggerMicOrInterrupt()
        }

        override fun onSubmitText(text: String) {
            submitPrompt(text, captureScreen = true)
        }

        override fun onAskCurrentScreen() {
            submitPrompt("请帮我看看当前手机屏幕上显示了什么，用简短口语化的 2～3 句话总结重点并告诉我下一步可以做什么。", captureScreen = true)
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
            agent.chatRuntime.collect { status ->
                if (active) onChatRuntimeChanged(status)
            }
        }
        scope.launch {
            agent.speakingItemId.collect { speakingId ->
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
        val service = PocketRunAccessibilityService.current() ?: return false
        active = true
        agent.isLiveScreenActive = true
        visionSupportedForCurrentModel = true
        lastPromptForVisionRetry = null
        lastSpokenMessageId = null
        wasSpeakingLive = false
        waitingForTurnCompletion = false
        sessionConversationId = null

        // Ensure app control uses Accessibility when Live Screen is active (unless user explicitly connected virtual display)
        service.setCaptionCallbacks(overlayCallbacks)

        val micGranted = hasRecordAudioPermission()
        val srAvailable = VoiceInputSession.isDirectRecognitionAvailable(context)
        val voiceReady = micGranted && srAvailable

        AgentForegroundService.startLiveScreen(
            context = context,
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
            mainHandler.postDelayed({
                if (active) {
                    PocketRunAccessibilityService.current()?.pressKey("HOME")
                }
            }, 220L)
        }
        if (voiceReady) {
            mainHandler.postDelayed({
                if (active && !waitingForTurnCompletion) startListeningInternal()
            }, 480L)
        }
        return true
    }

    override fun triggerMicOrInterrupt() {
        if (!active) return
        if (agent.speakingItemId.value == LIVE_SPEAK_ITEM_ID) {
            agent.stopSpeaking()
            wasSpeakingLive = false
        }
        if (_state.value.phase == LiveScreenPhase.LISTENING) {
            stopListeningInternal()
            publishState(
                phase = LiveScreenPhase.IDLE,
                stageLabel = "已暂停收音",
                captionText = "点「说话」「看当前屏」或「打字」继续",
            )
            return
        }
        if (waitingForTurnCompletion) return
        if (!hasRecordAudioPermission() || !VoiceInputSession.isDirectRecognitionAvailable(context)) {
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
        stopListeningInternal()
        agent.stopSpeaking()
        wasSpeakingLive = false
        waitingForTurnCompletion = true
        lastPromptForVisionRetry = clean

        publishState(
            phase = LiveScreenPhase.CAPTURING,
            stageLabel = "正在看当前屏幕…",
            captionText = "「$clean」",
        )

        captureExecutor.execute {
            if (!active) return@execute
            val service = PocketRunAccessibilityService.current()
            val fgPkg = service?.activeForegroundPackage().orEmpty()
            val screenshot: ChatImageAttachment? = if (captureScreen && visionSupportedForCurrentModel && service != null) {
                runCatching { service.captureScreenAttachment(context) }.getOrNull()
            } else {
                null
            }
            val uiSummary = if (service != null) {
                runCatching {
                    val tree = service.dumpNormalizedUiTree()
                    UiTreeSummaryFormatter.format(tree)
                }.getOrNull()
            } else {
                null
            }
            val liveObservation = buildString {
                append("liveScreenMode=true; foregroundApp=${uiSummary?.topPackage?.ifBlank { fgPkg } ?: fgPkg}")
                if (uiSummary != null && uiSummary.elementCount > 0) {
                    append("; liveUiNodeCount=${uiSummary.elementCount}; liveUiElements=\n")
                    append(uiSummary.text.take(3_600))
                }
            }
            scope.launch {
                if (!active) return@launch
                publishState(
                    phase = LiveScreenPhase.THINKING,
                    stageLabel = "看屏思考中…",
                    captionText = "「$clean」",
                    foregroundPackage = uiSummary?.topPackage?.ifBlank { fgPkg } ?: fgPkg,
                )
                runCatching {
                    agent.sendLiveScreenMessage(
                        conversationId = sessionConversationId,
                        prompt = clean,
                        liveObservation = liveObservation,
                        image = screenshot,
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
    }

    override fun decideApproval(nonce: String, approved: Boolean) {
        if (!active || nonce.isBlank()) return
        scope.launch {
            runCatching { agent.decideApproval(nonce, approved) }
        }
    }

    override fun stopSession(reason: String) {
        if (!active) return
        active = false
        agent.isLiveScreenActive = false
        waitingForTurnCompletion = false
        wasSpeakingLive = false
        lastPromptForVisionRetry = null
        stopListeningInternal()
        agent.stopSpeaking()
        if (agent.chatRuntime.value.phase in setOf(
                ChatPhase.STREAMING,
                ChatPhase.TOOL_EXECUTING,
                ChatPhase.WAITING_APPROVAL,
            )
        ) {
            scope.launch { runCatching { agent.cancelChatTurn() } }
        }
        PocketRunAccessibilityService.current()?.apply {
            setCaptionCallbacks(null)
            dismissOverlays()
        }
        AgentForegroundService.stop(context, notifyDone = false)
        _state.value = LiveScreenUiState(
            active = false,
            phase = LiveScreenPhase.IDLE,
            stageLabel = reason,
            captionText = "",
            conversationId = sessionConversationId,
        )
    }

    override fun close() {
        stopSession("服务已关闭")
        unregisterDisconnect()
        scope.cancel()
        captureExecutor.shutdownNow()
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
                    if (agent.liveVoicePlayback.value) {
                        var unavailable = false
                        agent.toggleSpeak(LIVE_SPEAK_ITEM_ID, reply) {
                            unavailable = true
                        }
                        if (!unavailable) {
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
        if (!hasRecordAudioPermission() || !VoiceInputSession.isDirectRecognitionAvailable(context)) return
        mainHandler.postDelayed({
            if (active && !waitingForTurnCompletion && agent.speakingItemId.value != LIVE_SPEAK_ITEM_ID) {
                startListeningInternal()
            }
        }, 450L)
    }

    private fun startListeningInternal() {
        mainHandler.post {
            if (!active) return@post
            stopListeningOnMain()
            val session = VoiceInputSession(
                context = context,
                onListeningChanged = { listening ->
                    if (active && listening) {
                        publishState(
                            phase = LiveScreenPhase.LISTENING,
                            stageLabel = "聆听中…",
                            captionText = "请说出你想让助手在当前屏幕做的事…",
                        )
                    }
                },
                onPartialText = { partial ->
                    if (active) {
                        publishState(
                            phase = LiveScreenPhase.LISTENING,
                            stageLabel = "正在识别…",
                            captionText = "「$partial」",
                        )
                    }
                },
                onFinalText = { finalText ->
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
            voiceSession = session
            session.start()
        }
    }

    private fun stopListeningInternal() {
        mainHandler.post { stopListeningOnMain() }
    }

    private fun stopListeningOnMain() {
        voiceSession?.destroy()
        voiceSession = null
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
            LiveScreenPhase.LISTENING -> Color.parseColor("#EF4444")
            LiveScreenPhase.CAPTURING, LiveScreenPhase.THINKING -> Color.parseColor("#3B82F6")
            LiveScreenPhase.ACTING -> Color.parseColor("#10B981")
            LiveScreenPhase.WAITING_APPROVAL -> Color.parseColor("#F59E0B")
            LiveScreenPhase.SPEAKING -> Color.parseColor("#8B5CF6")
            LiveScreenPhase.ERROR -> Color.parseColor("#EF4444")
            LiveScreenPhase.IDLE -> Color.parseColor("#3B82F6")
        }

        if (active && agent.showCaptionOverlay.value) {
            PocketRunAccessibilityService.current()?.updateCaptionOverlay(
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
            AgentForegroundService.startLiveScreen(
                context = context,
                title = "PocketRun · $stageLabel",
                body = captionText.ifBlank { "实时看屏运行中 · 点停止可随时退出" },
                withMicrophone = phase == LiveScreenPhase.LISTENING && hasRecordAudioPermission(),
            )
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val LIVE_SPEAK_ITEM_ID = "__live_screen_reply__"
    }
}
