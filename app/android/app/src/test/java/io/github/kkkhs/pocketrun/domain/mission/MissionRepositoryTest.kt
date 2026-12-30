package io.github.kkkhs.pocketrun.domain.mission

import android.app.Activity
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.domain.model.ModelCredentialStorage
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MissionRepositoryTest {
    private class InMemoryScheduledTaskRepo : ScheduledTaskRepository {
        private val tasks = mutableListOf<ScheduledTask>()
        private var seq = 0

        override fun list(): List<ScheduledTask> = tasks.toList()
        override fun get(id: String): ScheduledTask? = tasks.firstOrNull { it.id == id }

        override fun create(
            title: String,
            prompt: String,
            scheduleKind: ScheduleKind,
            hour: Int,
            minute: Int,
            intervalHours: Int,
            nowMillis: Long,
        ): ScheduledTask {
            val task = ScheduledTask(
                id = "task_${++seq}",
                title = title,
                prompt = prompt,
                scheduleKind = scheduleKind,
                hour = hour,
                minute = minute,
                intervalHours = intervalHours,
                enabled = true,
                createdAtMillis = nowMillis,
                nextRunAtMillis = nowMillis + 60_000L,
            )
            tasks += task
            return task
        }

        override fun setEnabled(id: String, enabled: Boolean, nowMillis: Long): List<ScheduledTask> {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) {
                tasks[idx] = tasks[idx].copy(enabled = enabled, nextRunAtMillis = if (enabled) nowMillis + 60_000L else 0L)
            }
            return list()
        }

        override fun update(
            id: String,
            title: String,
            prompt: String,
            scheduleKind: ScheduleKind,
            hour: Int,
            minute: Int,
            intervalHours: Int,
            nowMillis: Long,
        ): ScheduledTask {
            val idx = tasks.indexOfFirst { it.id == id }
            val updated = tasks[idx].copy(
                title = title,
                prompt = prompt,
                scheduleKind = scheduleKind,
                hour = hour,
                minute = minute,
                intervalHours = intervalHours,
            )
            tasks[idx] = updated
            return updated
        }

        override fun markRunning(id: String, nowMillis: Long): List<ScheduledTask> {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) tasks[idx] = tasks[idx].copy(lastStatus = "running", lastRunAtMillis = nowMillis)
            return list()
        }

        override fun recordCompletion(
            id: String,
            succeeded: Boolean,
            summary: String,
            conversationId: String?,
            nowMillis: Long,
        ): List<ScheduledTask> {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) {
                tasks[idx] = tasks[idx].copy(
                    lastStatus = if (succeeded) "succeeded" else "failed",
                    lastSummary = summary,
                    lastConversationId = conversationId,
                    nextRunAtMillis = nowMillis + 3_600_000L,
                )
            }
            return list()
        }

        override fun delete(id: String): List<ScheduledTask> {
            tasks.removeAll { it.id == id }
            return list()
        }

        fun setNextRun(id: String, nextRunAtMillis: Long) {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) tasks[idx] = tasks[idx].copy(nextRunAtMillis = nextRunAtMillis)
        }
    }

    private class InMemoryInboxStorage : AgentInboxStorage {
        private val items = mutableListOf<AgentInboxItem>()

        override fun list(): List<AgentInboxItem> = items.toList()
        override fun add(item: AgentInboxItem): List<AgentInboxItem> {
            if (!item.conversationId.isNullOrBlank()) {
                items.removeAll { it.conversationId == item.conversationId && it.kind == item.kind && it.taskId == item.taskId }
            }
            items.add(0, item)
            return list()
        }

        override fun markStatus(id: String, status: InboxItemStatus): List<AgentInboxItem> {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) items[idx] = items[idx].copy(status = status)
            return list()
        }

        override fun markConversationRead(conversationId: String): List<AgentInboxItem> {
            for (i in items.indices) {
                if (items[i].conversationId == conversationId && items[i].status == InboxItemStatus.UNREAD) {
                    items[i] = items[i].copy(status = InboxItemStatus.READ)
                }
            }
            return list()
        }

        override fun markAllRead(): List<AgentInboxItem> {
            for (i in items.indices) {
                if (items[i].status == InboxItemStatus.UNREAD) items[i] = items[i].copy(status = InboxItemStatus.READ)
            }
            return list()
        }

        override fun delete(id: String): List<AgentInboxItem> {
            items.removeAll { it.id == id }
            return list()
        }

        override fun clearDone(): List<AgentInboxItem> {
            items.removeAll { it.status == InboxItemStatus.DONE }
            return list()
        }

        override fun close() = Unit
    }

    private class FakeModelStorage(var credential: ModelCredential?) : ModelCredentialStorage {
        override fun load(): ModelCredential? = credential
        override fun listProfiles(): List<ModelProfileSummary> = emptyList()
        override fun saveProfile(id: String, name: String, settings: ModelSettings, suppliedKey: String) = emptyList<ModelProfileSummary>()
        override fun activateProfile(id: String): ModelCredential = error("unused")
        override fun deleteProfile(id: String) = emptyList<ModelProfileSummary>()
    }

    private class FakeScheduledChatExecutor(
        var approvalMode: ChatApprovalMode = ChatApprovalMode.ASK_SENSITIVE,
    ) : ScheduledChatExecutor {
        var turnActive = false
        val startedPrompts = mutableListOf<Pair<String, String>>()
        val approvalModeHistory = mutableListOf<ChatApprovalMode>()
        private var convSeq = 0

        override fun isTurnActive(): Boolean = turnActive
        override fun currentApprovalMode(): ChatApprovalMode = approvalMode
        override fun overrideEngineApprovalMode(mode: ChatApprovalMode) {
            approvalMode = mode
            approvalModeHistory += mode
        }

        override suspend fun createScheduledConversation(title: String): ChatConversation {
            val id = "conv_sched_${++convSeq}"
            return ChatConversation(id, title, 1_000L, 1_000L, emptyList())
        }

        override suspend fun sendScheduledTurn(
            conversationId: String,
            prompt: String,
            activity: Activity?,
        ): ChatRuntimeStatus {
            turnActive = true
            startedPrompts += conversationId to prompt
            return ChatRuntimeStatus(
                phase = ChatPhase.STREAMING,
                conversationId = conversationId,
                taskId = "t1",
                streamingText = "",
                pendingApproval = null,
                activeTools = emptyList(),
                rounds = 1,
                outputTokens = 0L,
                code = null,
                errorMessage = null,
            )
        }
    }

    @Test
    fun managesScheduledTasksAndInboxLifecycleWithAlarmSync() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = InMemoryScheduledTaskRepo()
        val inboxStore = InMemoryInboxStorage()
        var alarmSyncCalls = 0
        val repo = MissionRepository(
            scheduledTaskStore = taskStore,
            inboxStorage = inboxStore,
            onSyncAlarm = { alarmSyncCalls++ },
            nowMillis = { 10_000L },
            ioDispatcher = dispatcher,
        )

        val created = repo.createScheduledTask("早报", "汇总新闻", ScheduleKind.DAILY, 8, 30)
        assertEquals(1, repo.scheduledTasks.value.size)
        assertEquals(1, repo.enabledTaskCount())
        assertEquals(1, alarmSyncCalls)

        repo.toggleScheduledTask(created.id, false)
        assertEquals(0, repo.enabledTaskCount())
        assertEquals(2, alarmSyncCalls)

        repo.updateScheduledTask(created.id, "科技早报", "汇总 AI 新闻", ScheduleKind.INTERVAL_HOURS, 8, 30, 6)
        assertEquals("科技早报", repo.scheduledTasks.value.single().title)

        // Pin & inbox status mutations
        repo.pinMessageToInbox("收藏回复", "**要点1**\n- 要点2", "conv-1")
        assertEquals(1, repo.inboxItems.value.size)
        val pinned = repo.inboxItems.value.single()
        assertEquals(InboxItemStatus.UNREAD, pinned.status)
        assertEquals(InboxItemKind.BRIEFING, pinned.kind)

        repo.markConversationRead("conv-1")
        assertEquals(InboxItemStatus.READ, repo.inboxItems.value.single().status)

        repo.markInboxItemStatus(pinned.id, InboxItemStatus.DONE)
        repo.clearDoneInboxItems()
        assertTrue(repo.inboxItems.value.isEmpty())

        // Completed chat recording rules: plain foreground turn is skipped; file artifact & research are recorded.
        val plainConv = ChatConversation("conv-plain", "闲聊", 1L, 2L, emptyList())
        val plainMsg = ChatMessage(
            id = "m1",
            role = "assistant",
            text = "你好",
            timestampMillis = 2L,
            tools = emptyList(),
            outputTokens = 5L,
        )
        assertNull(repo.recordCompletedChatToInbox(plainConv, plainMsg, isBackground = false))

        val artifactConv = ChatConversation("conv-file", "写周报", 1L, 3L, emptyList())
        val artifactMsg = ChatMessage(
            id = "m2",
            role = "assistant",
            text = "已生成周报。",
            timestampMillis = 3L,
            tools = listOf(ChatToolTrace("workspace.write_file", "succeeded", "path=reports/weekly.md")),
            outputTokens = 10L,
        )
        repo.recordCompletedChatToInbox(artifactConv, artifactMsg, isBackground = false)
        val artifactItem = repo.inboxItems.value.single()
        assertEquals(InboxItemKind.ARTIFACT, artifactItem.kind)
        assertEquals("reports/weekly.md", artifactItem.artifactPath)
        assertEquals(InboxItemStatus.UNREAD, artifactItem.status)

        repo.deleteScheduledTask(created.id)
        assertTrue(repo.scheduledTasks.value.isEmpty())
        repo.close()
    }

    @Test
    fun scheduledTaskRunnerExecutesDueTasksSeriallyEscalatesApprovalAndDeliversBriefing() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = InMemoryScheduledTaskRepo()
        val inboxStore = InMemoryInboxStorage()
        var now = 100_000L
        val missionRepo = MissionRepository(taskStore, inboxStore, nowMillis = { now }, ioDispatcher = dispatcher)
        val modelRepo = ModelConfigRepository(
            storage = FakeModelStorage(ModelCredential(ModelSettings.DEFAULT, "test-secret-credential-123456")),
            debugBuild = false,
            ioDispatcher = dispatcher,
        )
        val executor = FakeScheduledChatExecutor(approvalMode = ChatApprovalMode.ASK_SENSITIVE)
        var idleStops = 0
        val runner = ScheduledTaskRunner(
            missionRepository = missionRepo,
            modelRepository = modelRepo,
            chatExecutor = executor,
            stopForegroundWhenIdle = { idleStops++ },
            nowMillis = { now },
        )

        // When no tasks are due, stops foreground service immediately.
        runner.runDueScheduledTasks(null)
        assertEquals(1, idleStops)

        val t1 = missionRepo.createScheduledTask("早报", "总结今天科技新闻", ScheduleKind.DAILY, 8, 0)
        val t2 = missionRepo.createScheduledTask("晚报", "总结今天财经新闻", ScheduleKind.DAILY, 20, 0)
        taskStore.setNextRun(t1.id, now - 1_000L)
        taskStore.setNextRun(t2.id, now + 30_000L)

        val runJob = async { runner.runDueScheduledTasks(null) }
        runCurrent()

        // First due task started, approval mode escalated ASK_SENSITIVE -> AUTO_SAFE.
        assertEquals(1, executor.startedPrompts.size)
        assertEquals(ChatApprovalMode.AUTO_SAFE, executor.approvalMode)
        val (conv1Id, prompt1) = executor.startedPrompts[0]
        assertEquals("总结今天科技新闻", prompt1)
        assertEquals("早报", runner.currentNotificationContext()?.title)
        assertTrue(runner.currentNotificationContext()?.isBackground == true)

        // Settle first task -> restores approval mode, writes briefing to inbox, starts second due task.
        executor.turnActive = false
        val conv1 = ChatConversation(
            id = conv1Id,
            title = "「定时」早报",
            createdAtMillis = now,
            updatedAtMillis = now,
            messages = listOf(
                ChatMessage(
                    id = "a1",
                    role = "assistant",
                    text = "今日科技早报内容",
                    timestampMillis = now,
                    outputTokens = 20L,
                    tools = listOf(ChatToolTrace("web.search", "succeeded", "ok")),
                ),
            ),
        )
        assertTrue(
            runner.onChatTurnSettled(
                ChatRuntimeStatus(ChatPhase.COMPLETED, conv1Id, "t1", "今日科技早报内容", null, emptyList(), 1, 20L, null, null),
                conv1,
            ),
        )
        runCurrent()

        // Second due task now running.
        assertEquals(2, executor.startedPrompts.size)
        val (conv2Id, prompt2) = executor.startedPrompts[1]
        assertEquals("总结今天财经新闻", prompt2)

        executor.turnActive = false
        assertTrue(
            runner.onChatTurnSettled(
                ChatRuntimeStatus(ChatPhase.FAILED, conv2Id, "t2", "", null, emptyList(), 1, 0L, "NET", "网络超时"),
                null,
            ),
        )
        runJob.await()

        assertEquals(ChatApprovalMode.ASK_SENSITIVE, executor.approvalMode)
        assertEquals("succeeded", taskStore.get(t1.id)?.lastStatus)
        assertEquals("failed", taskStore.get(t2.id)?.lastStatus)
        assertEquals(2, missionRepo.inboxItems.value.size)
        assertEquals(InboxItemKind.ALERT, missionRepo.inboxItems.value[0].kind)
        assertEquals(InboxItemKind.BRIEFING, missionRepo.inboxItems.value[1].kind)
        assertEquals(1, missionRepo.inboxItems.value[1].sourceCount)

        // Unrelated conversation returns false
        assertFalse(
            runner.onChatTurnSettled(
                ChatRuntimeStatus(ChatPhase.COMPLETED, "other-conv", null, "ok", null, emptyList(), 1, 5L, null, null),
                null,
            ),
        )
        missionRepo.close()
    }
}
