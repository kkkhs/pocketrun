package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
import io.github.kkkhs.pocketrun.domain.mission.AgentInboxStorage
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskRepository
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeScheduledTaskStore : ScheduledTaskRepository {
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
                nextRunAtMillis = nowMillis + seq * 60_000L,
            )
            tasks += task
            return task
        }

        override fun setEnabled(id: String, enabled: Boolean, nowMillis: Long): List<ScheduledTask> {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx >= 0) {
                tasks[idx] = tasks[idx].copy(
                    enabled = enabled,
                    nextRunAtMillis = if (enabled) nowMillis + 60_000L else 0L,
                )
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

        override fun markRunning(id: String, nowMillis: Long): List<ScheduledTask> = list()
        override fun recordCompletion(
            id: String,
            succeeded: Boolean,
            summary: String,
            conversationId: String?,
            nowMillis: Long,
        ): List<ScheduledTask> = list()

        override fun delete(id: String): List<ScheduledTask> {
            tasks.removeAll { it.id == id }
            return list()
        }
    }

    private class FakeInboxStorage : AgentInboxStorage {
        private val items = mutableListOf<AgentInboxItem>()

        override fun list(): List<AgentInboxItem> = items.toList()
        override fun add(item: AgentInboxItem): List<AgentInboxItem> {
            items.add(0, item)
            return list()
        }

        override fun markStatus(id: String, status: InboxItemStatus): List<AgentInboxItem> {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) items[idx] = items[idx].copy(status = status)
            return list()
        }

        override fun markConversationRead(conversationId: String): List<AgentInboxItem> = list()

        override fun markAllRead(): List<AgentInboxItem> {
            for (i in items.indices) {
                if (items[i].status == InboxItemStatus.UNREAD) {
                    items[i] = items[i].copy(status = InboxItemStatus.READ)
                }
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

    private class FakeTasksChatPort : TasksChatPort {
        override val chatRuntime = MutableStateFlow(IDLE_CHAT_RUNTIME_STATUS)
        val approvalDecisions = mutableListOf<Pair<String, Boolean>>()
        var cancelCalls = 0
        var runNowResult: Result<String> = Result.success("conv_run_1")

        override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean {
            approvalDecisions += requestNonce to approve
            return true
        }

        override suspend fun cancelChatTurn() {
            cancelCalls++
        }

        override suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String =
            runNowResult.getOrThrow()
    }

    private class FakeTasksSpeechPort : TasksSpeechPort {
        override val speakingItemId = MutableStateFlow<String?>(null)
        var unavailableMessage: String? = null
        val spokenTexts = mutableListOf<Pair<String, String>>()

        override fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit) {
            val err = unavailableMessage
            if (err != null) {
                onUnavailable(err)
                return
            }
            spokenTexts += itemId to markdownText
            speakingItemId.value = if (speakingItemId.value == itemId) null else itemId
        }
    }

    @Test
    fun derivesKpiCountersFiltersInboxAndHandlesInboxActionsWithEffects() =
        runTest(mainDispatcherRule.testDispatcher) {
            val taskStore = FakeScheduledTaskStore()
            val inboxStore = FakeInboxStorage()
            val repo = MissionRepository(
                scheduledTaskStore = taskStore,
                inboxStorage = inboxStore,
                nowMillis = { 2_000_000L },
                ioDispatcher = mainDispatcherRule.testDispatcher,
            )
            val chatPort = FakeTasksChatPort()
            val speechPort = FakeTasksSpeechPort()

            val todayItem = AgentInboxItem(
                id = "i1",
                kind = InboxItemKind.BRIEFING,
                title = "早报",
                summary = "今天 AI 要闻",
                conversationId = "conv_1",
                createdAtMillis = 2_000_000L,
                status = InboxItemStatus.UNREAD,
            )
            val yesterdayReadItem = AgentInboxItem(
                id = "i2",
                kind = InboxItemKind.RESEARCH,
                title = "调研",
                summary = "昨天报告",
                conversationId = "conv_2",
                createdAtMillis = 1_000_000L,
                status = InboxItemStatus.READ,
            )
            val doneItem = AgentInboxItem(
                id = "i3",
                kind = InboxItemKind.ARTIFACT,
                title = "已完成文件",
                summary = "已归档",
                conversationId = "conv_3",
                createdAtMillis = 2_000_000L,
                status = InboxItemStatus.DONE,
            )
            repo.addInboxItem(doneItem)
            repo.addInboxItem(yesterdayReadItem)
            repo.addInboxItem(todayItem)

            val vm = TasksViewModel(
                missionRepository = repo,
                chatPort = chatPort,
                speechPort = speechPort,
                isSameLocalDay = { ts -> ts >= 2_000_000L },
                formatNextRunLabel = { "明天 08:30" },
            )
            val effects = mutableListOf<TasksUiEffect>()
            val collector = launch { vm.effects.collect { effects += it } }
            advanceUntilIdle()

            // KPI counters & default PENDING filter
            assertEquals(1, vm.uiState.value.unreadCount)
            assertEquals(2, vm.uiState.value.pendingCount)
            assertEquals(1, vm.uiState.value.doneCount)
            assertEquals(2, vm.uiState.value.todayCount)
            assertEquals(listOf("i1", "i2"), vm.uiState.value.filteredInbox.map { it.id })

            // Switch filters: TODAY -> ALL -> PENDING
            vm.onAction(TasksAction.SelectInboxFilter(InboxFilter.TODAY))
            advanceUntilIdle()
            assertEquals(listOf("i1", "i3"), vm.uiState.value.filteredInbox.map { it.id })

            vm.onAction(TasksAction.SelectInboxFilter(InboxFilter.ALL))
            advanceUntilIdle()
            assertEquals(3, vm.uiState.value.filteredInbox.size)

            // Opening unread item marks it READ and emits OpenConversation effect
            vm.onAction(TasksAction.OpenInboxItem(todayItem))
            advanceUntilIdle()
            assertEquals(0, vm.uiState.value.unreadCount)
            assertTrue(effects.contains(TasksUiEffect.OpenConversation("conv_1")))

            // Speech toggle & unavailable toast effect
            vm.onAction(TasksAction.ToggleSpeakInboxItem(todayItem))
            advanceUntilIdle()
            assertEquals("i1", vm.uiState.value.speakingItemId)
            assertEquals("早报。今天 AI 要闻", speechPort.spokenTexts.single().second)

            speechPort.unavailableMessage = "当前设备未启用系统语音朗读引擎"
            vm.onAction(TasksAction.ToggleSpeakInboxItem(todayItem))
            advanceUntilIdle()
            assertTrue(effects.contains(TasksUiEffect.ShowToast("当前设备未启用系统语音朗读引擎")))

            // Toggle done & clear done & delete
            vm.onAction(TasksAction.ToggleInboxDone(yesterdayReadItem))
            advanceUntilIdle()
            assertEquals(2, vm.uiState.value.doneCount)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已标为已处理")))

            vm.onAction(TasksAction.ClearDoneInbox)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.inboxItems.size)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已清理已处理动态")))

            vm.onAction(TasksAction.DeleteInboxItem("i1"))
            advanceUntilIdle()
            assertTrue(vm.uiState.value.inboxItems.isEmpty())
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已移除该动态")))

            collector.cancel()
            repo.close()
        }

    @Test
    fun createsEditsTogglesDeletesWithConfirmationAndDispatchesApprovalAndRunNow() =
        runTest(mainDispatcherRule.testDispatcher) {
            val taskStore = FakeScheduledTaskStore()
            val inboxStore = FakeInboxStorage()
            val repo = MissionRepository(
                scheduledTaskStore = taskStore,
                inboxStorage = inboxStore,
                nowMillis = { 5_000_000L },
                ioDispatcher = mainDispatcherRule.testDispatcher,
            )
            val chatPort = FakeTasksChatPort()
            val speechPort = FakeTasksSpeechPort()
            val vm = TasksViewModel(
                missionRepository = repo,
                chatPort = chatPort,
                speechPort = speechPort,
                formatNextRunLabel = { "明天 08:30" },
            )
            val effects = mutableListOf<TasksUiEffect>()
            val collector = launch { vm.effects.collect { effects += it } }

            // Create new scheduled task -> switches to SCHEDULES tab and emits toast
            vm.onAction(TasksAction.OpenCreateSheet)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.showCreateSheet)

            vm.onAction(
                TasksAction.SaveScheduledTask(
                    title = "早间简报",
                    prompt = "整理今日要闻",
                    kind = ScheduleKind.DAILY,
                    hour = 8,
                    minute = 30,
                    intervalHours = 4,
                ),
            )
            advanceUntilIdle()
            assertFalse(vm.uiState.value.showCreateSheet)
            assertEquals(MissionTab.SCHEDULES, vm.uiState.value.activeTab)
            assertEquals(1, vm.uiState.value.tasks.size)
            assertEquals(1, vm.uiState.value.enabledTaskCount)
            assertNotNull(vm.uiState.value.nextTask)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已创建，下次执行：明天 08:30")))

            // Edit task
            val created = vm.uiState.value.tasks.single()
            vm.onAction(TasksAction.OpenEditSheet(created))
            advanceUntilIdle()
            assertEquals(created.id, vm.uiState.value.editingTask?.id)

            vm.onAction(
                TasksAction.SaveScheduledTask(
                    title = "AI 科技简报",
                    prompt = "联网检索 5 条要闻",
                    kind = ScheduleKind.INTERVAL_HOURS,
                    hour = 8,
                    minute = 30,
                    intervalHours = 6,
                ),
            )
            advanceUntilIdle()
            assertNull(vm.uiState.value.editingTask)
            assertEquals("AI 科技简报", vm.uiState.value.tasks.single().title)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已更新「AI 科技简报」· 下次：明天 08:30")))

            // Toggle disabled then apply built-in template
            val updated = vm.uiState.value.tasks.single()
            vm.onAction(TasksAction.ToggleScheduledTask(updated, false))
            advanceUntilIdle()
            assertEquals(0, vm.uiState.value.enabledTaskCount)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已暂停「AI 科技简报」")))

            vm.onAction(TasksAction.ApplyTemplate(BUILTIN_TEMPLATES.first()))
            advanceUntilIdle()
            assertEquals(2, vm.uiState.value.tasks.size)
            assertEquals(1, vm.uiState.value.enabledTaskCount)
            assertEquals(BUILTIN_TEMPLATES.first().title, vm.uiState.value.nextTask?.title)

            // Two-step delete confirmation: cancel preserves, confirm deletes + emits toast
            vm.onAction(TasksAction.RequestDeleteTask(updated))
            advanceUntilIdle()
            assertEquals(updated.id, vm.uiState.value.pendingDeleteTask?.id)

            vm.onAction(TasksAction.CancelDeleteTask)
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeleteTask)
            assertEquals(2, vm.uiState.value.tasks.size)

            vm.onAction(TasksAction.RequestDeleteTask(updated))
            vm.onAction(TasksAction.ConfirmDeleteTask)
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeleteTask)
            assertEquals(1, vm.uiState.value.tasks.size)
            assertTrue(effects.contains(TasksUiEffect.ShowToast("已删除「AI 科技简报」")))

            // Run now success & error toast
            val remaining = vm.uiState.value.tasks.single()
            vm.onAction(TasksAction.RunScheduledTaskNow(remaining.id, null))
            advanceUntilIdle()
            assertTrue(effects.contains(TasksUiEffect.OpenConversation("conv_run_1")))

            chatPort.runNowResult = Result.failure(IllegalStateException("未配置 API Key"))
            vm.onAction(TasksAction.RunScheduledTaskNow(remaining.id, null))
            advanceUntilIdle()
            assertTrue(effects.contains(TasksUiEffect.ShowToast("未配置 API Key")))

            // Approval & active-turn cancel dispatching
            chatPort.chatRuntime.value = IDLE_CHAT_RUNTIME_STATUS.copy(
                phase = ChatPhase.WAITING_APPROVAL,
                pendingApproval = PendingChatApproval("nonce-9", "hash", "app.tap", "target", "x=10,y=20"),
            )
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isActiveTurn)

            vm.onAction(TasksAction.DecideApproval("nonce-9", true))
            vm.onAction(TasksAction.CancelActiveTurn)
            advanceUntilIdle()
            assertEquals(listOf("nonce-9" to true), chatPort.approvalDecisions)
            assertEquals(1, chatPort.cancelCalls)

            collector.cancel()
            repo.close()
        }
}
