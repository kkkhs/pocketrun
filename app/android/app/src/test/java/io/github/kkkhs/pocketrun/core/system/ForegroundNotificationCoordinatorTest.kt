package io.github.kkkhs.pocketrun.core.system

import io.github.kkkhs.pocketrun.LiveScreenPhase
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundNotificationCoordinatorTest {
    private sealed class Event {
        data class ChatOngoing(
            val title: String,
            val body: String,
            val steps: Int,
            val approvalNonce: String?,
            val approvalSummary: String?,
        ) : Event()

        data class LiveScreen(
            val title: String,
            val body: String,
            val withMic: Boolean,
        ) : Event()

        data class Stop(
            val notifyDone: Boolean,
            val title: String,
            val body: String,
            val conversationId: String?,
        ) : Event()
    }

    private class RecordingSink : ForegroundNotificationSink {
        val events = mutableListOf<Event>()

        override fun showChatOngoing(
            title: String,
            body: String,
            steps: Int,
            approvalNonce: String?,
            approvalSummary: String?,
        ) {
            events += Event.ChatOngoing(title, body, steps, approvalNonce, approvalSummary)
        }

        override fun showLiveScreen(title: String, body: String, withMicrophone: Boolean) {
            events += Event.LiveScreen(title, body, withMicrophone)
        }

        override fun stop(notifyDone: Boolean, title: String, body: String, conversationId: String?) {
            events += Event.Stop(notifyDone, title, body, conversationId)
        }
    }

    private fun status(
        phase: ChatPhase = ChatPhase.IDLE,
        conversationId: String? = null,
        streamingText: String = "",
        activeTools: List<ChatToolTrace> = emptyList(),
        pendingApproval: PendingChatApproval? = null,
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
        code = null,
        errorMessage = errorMessage,
        latestPreviewUri = null,
    )

    @Test
    fun drivesChatLifecycleDeduplicatesStreamingTokensAndNotifiesDoneOnlyInBackground() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val chatFlow = MutableStateFlow(status())
        val liveFlow = MutableStateFlow(LiveScreenUiState())
        val inForeground = MutableStateFlow(true)
        val toolHint = MutableStateFlow<String?>(null)
        val sink = RecordingSink()

        val coordinator = ForegroundNotificationCoordinator(
            chatRuntime = chatFlow,
            liveState = liveFlow,
            inForeground = inForeground,
            sink = sink,
            activeToolHint = toolHint,
            dispatcher = dispatcher,
        )
        coordinator.start()
        runCurrent()
        // Initial IDLE state does not trigger redundant stop calls.
        assertTrue(sink.events.isEmpty())

        // Streaming emits once even when multiple text chunks stream in.
        chatFlow.value = status(phase = ChatPhase.STREAMING, conversationId = "conv-1", streamingText = "你好")
        runCurrent()
        chatFlow.value = status(phase = ChatPhase.STREAMING, conversationId = "conv-1", streamingText = "你好，世界")
        runCurrent()
        assertEquals(1, sink.events.size)
        assertEquals(
            Event.ChatOngoing("PocketRun 正在运行", "正在思考并生成回复…", 0, null, null),
            sink.events[0],
        )

        // Tool execution formats domain-specific progress copy from activeToolHint.
        toolHint.value = "web.search"
        chatFlow.value = status(phase = ChatPhase.TOOL_EXECUTING, conversationId = "conv-1")
        runCurrent()
        assertEquals(
            Event.ChatOngoing("PocketRun 正在运行", "正在联网检索最新信息…", 0, null, null),
            sink.events.last(),
        )

        // Waiting approval attaches exact requestNonce and summary.
        toolHint.value = null
        chatFlow.value = status(
            phase = ChatPhase.WAITING_APPROVAL,
            conversationId = "conv-1",
            activeTools = listOf(ChatToolTrace("web.search", "succeeded", "ok")),
            pendingApproval = PendingChatApproval("nonce-9", "hash-9", "workspace.write_file", "notes.md", "notes.md"),
        )
        runCurrent()
        val approvalEvent = sink.events.last() as Event.ChatOngoing
        assertEquals("需要你的确认", approvalEvent.title)
        assertEquals("nonce-9", approvalEvent.approvalNonce)
        assertEquals(1, approvalEvent.steps)

        // Completing while app is in foreground stops without posting a done banner.
        chatFlow.value = status(
            phase = ChatPhase.COMPLETED,
            conversationId = "conv-1",
            streamingText = "已完成整理。",
        )
        runCurrent()
        val fgStop = sink.events.last() as Event.Stop
        assertFalse(fgStop.notifyDone)
        assertEquals("conv-1", fgStop.conversationId)

        // Completing while app is in background posts done notification.
        inForeground.value = false
        chatFlow.value = status(phase = ChatPhase.STREAMING, conversationId = "conv-2")
        runCurrent()
        chatFlow.value = status(
            phase = ChatPhase.COMPLETED,
            conversationId = "conv-2",
            streamingText = "后台任务结果已就绪。",
        )
        runCurrent()
        val bgStop = sink.events.last() as Event.Stop
        assertTrue(bgStop.notifyDone)
        assertEquals("PocketRun 任务已完成", bgStop.title)
        assertEquals("后台任务结果已就绪。", bgStop.body)
        assertEquals("conv-2", bgStop.conversationId)

        coordinator.close()
    }

    @Test
    fun liveScreenTakesPriorityOverChatNotificationsAndStopsCleanlyOnDeactivation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val chatFlow = MutableStateFlow(status())
        val liveFlow = MutableStateFlow(LiveScreenUiState())
        val inForeground = MutableStateFlow(false)
        val sink = RecordingSink()

        val coordinator = ForegroundNotificationCoordinator(
            chatRuntime = chatFlow,
            liveState = liveFlow,
            inForeground = inForeground,
            sink = sink,
            hasMicPermission = { true },
            dispatcher = dispatcher,
        )
        coordinator.start()
        runCurrent()

        // Activating live screen posts live notification with microphone flag.
        liveFlow.value = LiveScreenUiState(
            active = true,
            phase = LiveScreenPhase.LISTENING,
            stageLabel = "聆听中…",
            captionText = "请说出指令",
        )
        runCurrent()
        assertEquals(
            Event.LiveScreen("PocketRun · 聆听中…", "请说出指令", withMic = true),
            sink.events.single(),
        )

        // While live screen is active, chat streaming & completion must NOT overwrite or stop it.
        chatFlow.value = status(phase = ChatPhase.STREAMING, conversationId = "conv-live")
        runCurrent()
        chatFlow.value = status(phase = ChatPhase.COMPLETED, conversationId = "conv-live", streamingText = "已完成")
        runCurrent()
        assertEquals(1, sink.events.size)

        // Deactivating live screen when chat is idle stops the foreground service cleanly.
        liveFlow.value = LiveScreenUiState(active = false, phase = LiveScreenPhase.IDLE, stageLabel = "已停止")
        runCurrent()
        assertEquals(Event.Stop(notifyDone = false, "", "", null), sink.events.last())

        coordinator.close()
    }

    @Test
    fun scheduledBackgroundTaskUsesScheduledTitleAndNotifiesEvenWhenAppInForeground() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val chatFlow = MutableStateFlow(status())
        val liveFlow = MutableStateFlow(LiveScreenUiState())
        val inForeground = MutableStateFlow(true)
        val sink = RecordingSink()
        val scheduledCtx = ScheduledNotificationContext(
            conversationId = "conv-sched-1",
            title = "每日科技早报",
            isBackground = true,
        )

        val coordinator = ForegroundNotificationCoordinator(
            chatRuntime = chatFlow,
            liveState = liveFlow,
            inForeground = inForeground,
            sink = sink,
            scheduledContextProvider = { scheduledCtx },
            dispatcher = dispatcher,
        )
        coordinator.start()
        runCurrent()

        chatFlow.value = status(phase = ChatPhase.STREAMING, conversationId = "conv-sched-1")
        runCurrent()
        assertEquals("定时助手「每日科技早报」", (sink.events.last() as Event.ChatOngoing).title)

        chatFlow.value = status(
            phase = ChatPhase.COMPLETED,
            conversationId = "conv-sched-1",
            streamingText = "今日 3 条要闻",
        )
        runCurrent()
        val stop = sink.events.last() as Event.Stop
        assertTrue(stop.notifyDone)
        assertEquals("定时简报「每日科技早报」已送达", stop.title)
        assertEquals("今日 3 条要闻", stop.body)

        coordinator.close()
    }
}
