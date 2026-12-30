package io.github.kkkhs.pocketrun.engine.live

import io.github.kkkhs.pocketrun.CaptionOverlayCallbacks
import io.github.kkkhs.pocketrun.CaptionOverlayState
import io.github.kkkhs.pocketrun.LiveScreenPhase
import io.github.kkkhs.pocketrun.LiveScreenPolicy
import io.github.kkkhs.pocketrun.LiveVoiceScreenController
import io.github.kkkhs.pocketrun.RealtimeTransportMode
import io.github.kkkhs.pocketrun.UiTreeSummaryFormatter
import io.github.kkkhs.pocketrun.WebSocketRealtimeConfig
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import java.io.Closeable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveVoiceScreenControllerTest {
    private class FakeCapturePort : LiveScreenCapturePort {
        override var isConnected: Boolean = true
        var foregroundPkg: String = "com.android.settings"
        var screenshot: ChatImageAttachment? = ChatImageAttachment(
            localPath = "/tmp/live.jpg",
            width = 720,
            height = 1280,
            bytes = 2048,
            base64Data = "AQID",
            mimeType = "image/jpeg",
        )
        var uiSummary: UiTreeSummaryFormatter.Summary? = UiTreeSummaryFormatter.Summary(
            topPackage = "com.android.settings",
            elementCount = 2,
            rawNodeCount = 5,
            truncated = false,
            text = "[1] \"蓝牙\" center=(360,300) [clickable]",
        )
        var captureCount = 0
        var pressHomeCount = 0
        private var disconnectCb: (() -> Unit)? = null

        override fun activeForegroundPackage(): String = foregroundPkg
        override fun captureScreenAttachment(): ChatImageAttachment? {
            captureCount++
            return screenshot
        }
        override fun dumpUiSummary(): UiTreeSummaryFormatter.Summary? = uiSummary
        override fun pressHome(): Boolean {
            pressHomeCount++
            return true
        }
        override fun subscribeDisconnect(onDisconnect: () -> Unit): Closeable {
            disconnectCb = onDisconnect
            return Closeable { disconnectCb = null }
        }
        fun triggerDisconnect() { disconnectCb?.invoke() }
    }

    private class FakeOverlayPort : LiveOverlayPort {
        override val showCaptionOverlay = MutableStateFlow(true)
        var currentCallbacks: CaptionOverlayCallbacks? = null
            private set
        val captions = mutableListOf<CaptionOverlayState>()
        var dismissCount = 0

        override fun setCallbacks(callbacks: CaptionOverlayCallbacks?) { currentCallbacks = callbacks }
        override fun updateCaption(state: CaptionOverlayState) { captions += state }
        override fun dismissAll() { dismissCount++ }
    }

    private class FakeChatTurnPort : LiveChatTurnPort {
        data class TurnRequest(
            val conversationId: String?,
            val prompt: String,
            val liveObservation: String,
            val image: ChatImageAttachment?,
        )

        override val chatRuntime = MutableStateFlow(idleChatStatus())
        val sentTurns = mutableListOf<TurnRequest>()
        val approvalDecisions = mutableListOf<Pair<String, Boolean>>()
        var cancelCalls = 0
        var nextConversationId = "conv-live-1"
        var sendError: Throwable? = null

        override suspend fun sendLiveTurn(
            conversationId: String?,
            prompt: String,
            liveObservation: String,
            image: ChatImageAttachment?,
        ): ChatRuntimeStatus {
            sentTurns += TurnRequest(conversationId, prompt, liveObservation, image)
            sendError?.let { throw it }
            val next = idleChatStatus(
                phase = ChatPhase.STREAMING,
                conversationId = conversationId ?: nextConversationId,
            )
            chatRuntime.value = next
            return next
        }

        override suspend fun decideApproval(nonce: String, approved: Boolean): Boolean {
            approvalDecisions += nonce to approved
            return true
        }

        override suspend fun cancelTurn() {
            cancelCalls++
            chatRuntime.value = chatRuntime.value.copy(phase = ChatPhase.CANCELLED)
        }
    }

    private class FakeVoiceOutputPort : LiveVoiceOutputPort {
        override val speakingItemId = MutableStateFlow<String?>(null)
        override val liveVoicePlayback = MutableStateFlow(true)
        var micPermission = true
        var directSpeechAvailable = true
        var speakUnavailableReason: String? = null
        var startListeningCalls = 0
        var stopListeningCalls = 0
        var stopSpeakingCalls = 0
        val spokenTexts = mutableListOf<Pair<String, String>>()

        private var onListeningChanged: ((Boolean) -> Unit)? = null
        private var onPartial: ((String) -> Unit)? = null
        private var onFinal: ((String) -> Unit)? = null
        private var onError: ((String) -> Unit)? = null

        override fun speak(itemId: String, text: String, onUnavailable: (String) -> Unit) {
            val unavailable = speakUnavailableReason
            if (unavailable != null) {
                onUnavailable(unavailable)
                return
            }
            spokenTexts += itemId to text
            speakingItemId.value = itemId
        }

        override fun stopSpeaking() {
            stopSpeakingCalls++
            speakingItemId.value = null
        }

        override fun hasMicPermission(): Boolean = micPermission
        override fun isDirectSpeechAvailable(): Boolean = directSpeechAvailable

        override fun startListening(
            onListeningChanged: (Boolean) -> Unit,
            onPartial: (String) -> Unit,
            onFinal: (String) -> Unit,
            onError: (String) -> Unit,
        ) {
            startListeningCalls++
            this.onListeningChanged = onListeningChanged
            this.onPartial = onPartial
            this.onFinal = onFinal
            this.onError = onError
            onListeningChanged(true)
        }

        override fun stopListening() {
            stopListeningCalls++
        }

        fun emitPartial(text: String) { onPartial?.invoke(text) }
        fun emitFinal(text: String) { onFinal?.invoke(text) }
        fun finishSpeaking() { speakingItemId.value = null }
    }

    private class FakeForegroundPort : LiveForegroundPort {
        var isSessionActive = false
            private set
        val startedNotifications = mutableListOf<Triple<String, String, Boolean>>()
        var stopCalls = 0

        override fun setSessionActive(active: Boolean) { isSessionActive = active }
        override fun startLiveScreen(title: String, body: String, withMicrophone: Boolean) {
            startedNotifications += Triple(title, body, withMicrophone)
        }
        override fun stopLiveScreen(notifyDone: Boolean) { stopCalls++ }
    }

    private fun TestScope.createFixture(): Fixture {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val capture = FakeCapturePort()
        val overlay = FakeOverlayPort()
        val chat = FakeChatTurnPort()
        val voice = FakeVoiceOutputPort()
        val foreground = FakeForegroundPort()
        val controller = LiveVoiceScreenController(
            capturePort = capture,
            overlayPort = overlay,
            chatTurnPort = chat,
            voicePort = voice,
            foregroundPort = foreground,
            dispatcher = dispatcher,
            captureDispatcher = dispatcher,
        )
        return Fixture(controller, capture, overlay, chat, voice, foreground)
    }

    private data class Fixture(
        val controller: LiveVoiceScreenController,
        val capture: FakeCapturePort,
        val overlay: FakeOverlayPort,
        val chat: FakeChatTurnPort,
        val voice: FakeVoiceOutputPort,
        val foreground: FakeForegroundPort,
    ) : Closeable {
        override fun close() = controller.close()
    }

    @Test
    fun fullVoiceLoopCapturesActsSpeaksAndAutoResumesListening() = runTest {
        createFixture().use { f ->
            assertTrue(f.controller.startSession(minimizeToHome = true))
            assertTrue(f.foreground.isSessionActive)
            assertNotNull(f.overlay.currentCallbacks)
            assertEquals(LiveScreenPhase.LISTENING, f.controller.state.value.phase)

            // Minimize to home after 220ms and start listening after 480ms
            advanceTimeBy(220L)
            runCurrent()
            assertEquals(1, f.capture.pressHomeCount)

            advanceTimeBy(260L)
            runCurrent()
            assertEquals(1, f.voice.startListeningCalls)

            // Partial & final speech recognition -> triggers capture + sendLiveTurn
            f.voice.emitPartial("帮我打开")
            assertEquals("「帮我打开」", f.controller.state.value.captionText)

            f.voice.emitFinal("帮我打开蓝牙设置")
            runCurrent()
            assertEquals(1, f.capture.captureCount)
            assertEquals(1, f.chat.sentTurns.size)
            assertEquals("帮我打开蓝牙设置", f.chat.sentTurns.single().prompt)
            assertNotNull(f.chat.sentTurns.single().image)
            assertTrue(f.chat.sentTurns.single().liveObservation.contains("liveScreenMode=true"))
            assertTrue(f.chat.sentTurns.single().liveObservation.contains("com.android.settings"))

            // Tool execution updates ACTING state
            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.TOOL_EXECUTING,
                conversationId = "conv-live-1",
                activeTools = listOf(ChatToolTrace("app.tap", "running", "点击蓝牙")),
            )
            runCurrent()
            assertEquals(LiveScreenPhase.ACTING, f.controller.state.value.phase)
            assertTrue(f.controller.state.value.stageLabel.contains("正在点击屏幕"))

            // Completion triggers TTS playback
            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.COMPLETED,
                conversationId = "conv-live-1",
                streamingText = "已经帮你打开蓝牙页面。",
            )
            runCurrent()
            assertEquals(LiveScreenPhase.SPEAKING, f.controller.state.value.phase)
            assertEquals(1, f.voice.spokenTexts.size)

            // TTS finishes -> transitions to IDLE and schedules auto-resume listening after 450ms
            f.voice.finishSpeaking()
            runCurrent()
            assertEquals(LiveScreenPhase.IDLE, f.controller.state.value.phase)

            advanceTimeBy(450L)
            runCurrent()
            assertEquals(2, f.voice.startListeningCalls)
            assertEquals(LiveScreenPhase.LISTENING, f.controller.state.value.phase)
        }
    }

    @Test
    fun modelNoVisionAutomaticallyRetriesWithUiTreeOnly() = runTest {
        createFixture().use { f ->
            assertTrue(f.controller.startSession(minimizeToHome = false))
            runCurrent()

            f.controller.submitPrompt("总结当前页面", captureScreen = true)
            runCurrent()
            assertEquals(1, f.capture.captureCount)
            assertEquals(1, f.chat.sentTurns.size)
            assertNotNull(f.chat.sentTurns[0].image)

            // Model rejects vision -> controller falls back to UI-tree-only and retries without screenshot
            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.FAILED,
                conversationId = "conv-live-1",
                code = "MODEL_NO_VISION",
                errorMessage = "This model does not support image inputs",
            )
            runCurrent()

            assertFalse(f.controller.state.value.visionEnabled)
            assertEquals(1, f.capture.captureCount) // no second screenshot capture
            assertEquals(2, f.chat.sentTurns.size)
            assertNull(f.chat.sentTurns[1].image)
            assertEquals("总结当前页面", f.chat.sentTurns[1].prompt)

            // Retry succeeds
            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.COMPLETED,
                conversationId = "conv-live-1",
                streamingText = "当前在系统设置页面。",
            )
            runCurrent()
            assertEquals(LiveScreenPhase.SPEAKING, f.controller.state.value.phase)
        }
    }

    @Test
    fun inlineOverlayApprovalRoutesApproveAndRejectToChatTurnPort() = runTest {
        createFixture().use { f ->
            assertTrue(f.controller.startSession(minimizeToHome = false))
            runCurrent()
            f.controller.submitPrompt("点击确认按钮", captureScreen = true)
            runCurrent()

            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.WAITING_APPROVAL,
                conversationId = "conv-live-1",
                pendingApproval = PendingChatApproval(
                    requestNonce = "nonce-42",
                    requestHash = "hash-42",
                    tool = "app.tap",
                    target = "无障碍直控 · 点击 (360, 640)",
                    argumentsSummary = "(360, 640)",
                ),
            )
            runCurrent()

            assertEquals(LiveScreenPhase.WAITING_APPROVAL, f.controller.state.value.phase)
            val latestOverlay = f.overlay.captions.last()
            assertEquals("nonce-42", latestOverlay.approvalNonce)
            assertTrue(latestOverlay.approvalSummary.orEmpty().contains("点击屏幕"))

            f.overlay.currentCallbacks!!.onApprove("nonce-42", true)
            f.overlay.currentCallbacks!!.onApprove("nonce-43", false)
            runCurrent()
            assertEquals(listOf("nonce-42" to true, "nonce-43" to false), f.chat.approvalDecisions)
        }
    }

    @Test
    fun bargeInInterruptsSpeechAndTogglesListeningState() = runTest {
        createFixture().use { f ->
            assertTrue(f.controller.startSession(minimizeToHome = false))
            advanceTimeBy(480L)
            runCurrent()
            assertEquals(LiveScreenPhase.LISTENING, f.controller.state.value.phase)

            // Tap while LISTENING pauses listening
            f.controller.triggerMicOrInterrupt()
            assertEquals(LiveScreenPhase.IDLE, f.controller.state.value.phase)
            assertTrue(f.voice.stopListeningCalls >= 1)

            // Deliver completed turn to enter SPEAKING
            f.controller.submitPrompt("读一下屏幕", captureScreen = false)
            runCurrent()
            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.COMPLETED,
                conversationId = "conv-live-1",
                streamingText = "屏幕显示设置菜单。",
            )
            runCurrent()
            assertEquals(LiveScreenPhase.SPEAKING, f.controller.state.value.phase)

            // Barge-in during SPEAKING stops TTS and immediately resumes listening
            val listensBefore = f.voice.startListeningCalls
            f.controller.triggerMicOrInterrupt()
            assertTrue(f.voice.stopSpeakingCalls >= 1)
            assertNull(f.voice.speakingItemId.value)
            assertEquals(listensBefore + 1, f.voice.startListeningCalls)
            assertEquals(LiveScreenPhase.LISTENING, f.controller.state.value.phase)
        }
    }

    @Test
    fun accessibilityDisconnectStopsSessionCancelsTurnAndCleansUpOverlay() = runTest {
        createFixture().use { f ->
            assertTrue(f.controller.startSession(minimizeToHome = false))
            runCurrent()
            f.controller.submitPrompt("打开微信", captureScreen = true)
            runCurrent()
            assertEquals(ChatPhase.STREAMING, f.chat.chatRuntime.value.phase)

            f.capture.triggerDisconnect()
            runCurrent()

            assertFalse(f.controller.state.value.active)
            assertFalse(f.foreground.isSessionActive)
            assertTrue(f.controller.state.value.stageLabel.contains("无障碍服务已断开"))
            assertEquals(1, f.chat.cancelCalls)
            assertNull(f.overlay.currentCallbacks)
            assertTrue(f.overlay.dismissCount >= 1)
            assertTrue(f.foreground.stopCalls >= 1)
        }
    }

    @Test
    fun handlesDisconnectedStartNoMicFallbackAndMutedPlayback() = runTest {
        createFixture().use { f ->
            // Disconnected accessibility refuses startSession cleanly
            f.capture.isConnected = false
            assertFalse(f.controller.startSession())
            assertFalse(f.foreground.isSessionActive)

            // Connected without mic permission enters ready IDLE mode and accepts overlay text/screen actions
            f.capture.isConnected = true
            f.voice.micPermission = false
            f.voice.liveVoicePlayback.value = false
            assertTrue(f.controller.startSession(minimizeToHome = false))
            runCurrent()
            assertEquals(LiveScreenPhase.IDLE, f.controller.state.value.phase)
            assertFalse(f.controller.state.value.continuousVoice)
            assertEquals(0, f.voice.startListeningCalls)

            f.overlay.currentCallbacks!!.onAskCurrentScreen()
            runCurrent()
            assertEquals(1, f.chat.sentTurns.size)

            f.chat.chatRuntime.value = idleChatStatus(
                phase = ChatPhase.COMPLETED,
                conversationId = "conv-live-1",
                streamingText = "屏幕展示设置列表。",
            )
            runCurrent()
            // Muted playback skips TTS and returns to IDLE
            assertEquals(0, f.voice.spokenTexts.size)
            assertEquals(LiveScreenPhase.IDLE, f.controller.state.value.phase)
        }
    }

    @Test
    fun webSocketDuplexStubReportsClearDiagnosticsWithoutCrashingAndPreservesLiveScreenPolicy() {
        val stub = WebSocketDuplexTransportStub()
        assertEquals(RealtimeTransportMode.WEBSOCKET_DUPLEX, stub.mode)
        assertFalse(stub.state.value.active)

        val connectResult = stub.connect(WebSocketRealtimeConfig("wss://example.com/realtime", "qwen-omni-realtime"))
        assertTrue(connectResult.isFailure)
        assertEquals(LiveScreenPhase.ERROR, stub.state.value.phase)
        assertTrue(stub.state.value.lastError.orEmpty().contains("websocket_duplex"))

        assertFalse(stub.startSession(minimizeToHome = true))
        stub.submitPrompt("hello", captureScreen = true)
        stub.triggerMicOrInterrupt()
        stub.decideApproval("nonce-1", approved = true)
        assertFalse(stub.sendAudioChunk(ByteArray(320)))
        assertFalse(stub.sendScreenFrame(ByteArray(128)))
        assertFalse(stub.onToolCall("app.tap", mapOf("x" to 10, "y" to 20)))
        assertFalse(stub.state.value.active)
        assertNotNull(stub.state.value.lastError)

        stub.close()
        assertEquals(LiveScreenPhase.IDLE, stub.state.value.phase)
        assertFalse(stub.state.value.active)

        // Retain LiveScreenPolicy coverage previously in DualEngineDisplayPortTest
        assertTrue(LiveScreenPolicy.shouldFallbackToTextOnly("MODEL_NO_VISION", null))
        assertTrue(LiveScreenPolicy.shouldFallbackToTextOnly("HTTP_400", "This model does not support image_url inputs"))
        assertFalse(LiveScreenPolicy.shouldFallbackToTextOnly("NETWORK_TIMEOUT", "连接超时"))
        assertEquals("正在点击屏幕…", LiveScreenPolicy.formatToolActionStage("app.tap"))
        assertEquals("打开应用", LiveScreenPolicy.formatToolActionName("app.open"))
    }

    companion object {
        private fun idleChatStatus(
            phase: ChatPhase = ChatPhase.IDLE,
            conversationId: String? = null,
            streamingText: String = "",
            pendingApproval: PendingChatApproval? = null,
            activeTools: List<ChatToolTrace> = emptyList(),
            code: String? = null,
            errorMessage: String? = null,
        ) = ChatRuntimeStatus(
            phase = phase,
            conversationId = conversationId,
            taskId = null,
            streamingText = streamingText,
            pendingApproval = pendingApproval,
            activeTools = activeTools,
            rounds = 1,
            outputTokens = 0L,
            code = code,
            errorMessage = errorMessage,
            latestPreviewUri = null,
        )
    }
}
