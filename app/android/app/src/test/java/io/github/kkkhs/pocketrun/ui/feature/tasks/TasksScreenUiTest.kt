package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class TasksScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun inboxFilterPillsFilterPendingAndDoneItems() {
        val now = System.currentTimeMillis()
        val inbox = listOf(
            AgentInboxItem(
                id = "inbox_0000000000000001",
                kind = InboxItemKind.BRIEFING,
                title = "早间 AI 简报",
                summary = "今日重点进展总结",
                createdAtMillis = now,
                status = InboxItemStatus.UNREAD,
            ),
            AgentInboxItem(
                id = "inbox_0000000000000002",
                kind = InboxItemKind.ARTIFACT,
                title = "昨日已完成纪要",
                summary = "归档内容",
                createdAtMillis = now - 86_400_000L * 2,
                status = InboxItemStatus.DONE,
            ),
        )
        var filter = InboxFilter.PENDING
        fun build() = deriveTasksUiState(
            tasks = emptyList(),
            inboxItems = inbox,
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = MissionTab.INBOX,
            inboxFilter = filter,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = null,
        )
        var uiState by mutableStateOf(build())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        if (action is TasksAction.SelectInboxFilter) {
                            filter = action.filter
                            uiState = build()
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("早间 AI 简报").assertIsDisplayed()
        composeRule.onNodeWithText("昨日已完成纪要").assertDoesNotExist()

        composeRule.onNodeWithText("全部").performClick()
        composeRule.onNodeWithText("早间 AI 简报").assertIsDisplayed()
        composeRule.onNodeWithText("昨日已完成纪要").assertIsDisplayed()
    }

    @Test
    fun inboxEmptyStateShowsScheduleShortcutAndSwitchesTab() {
        var activeTab = MissionTab.INBOX
        fun build() = deriveTasksUiState(
            tasks = emptyList(),
            inboxItems = emptyList(),
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = activeTab,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = null,
        )
        var uiState by mutableStateOf(build())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        if (action is TasksAction.SelectTab) {
                            activeTab = action.tab
                            uiState = build()
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("当前待办与简报已全部处理完").assertIsDisplayed()
        composeRule.onNodeWithText("去配置定时助手").performClick()
        assertEquals(MissionTab.SCHEDULES, activeTab)
        composeRule.onNodeWithText("还没有定时任务").assertIsDisplayed()
    }

    @Test
    fun segmentedTabSwitcherTogglesBetweenInboxAndSchedules() {
        val now = System.currentTimeMillis()
        val task = sampleTask(now)
        var activeTab = MissionTab.INBOX
        fun build() = deriveTasksUiState(
            tasks = listOf(task),
            inboxItems = emptyList(),
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = activeTab,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = null,
        )
        var uiState by mutableStateOf(build())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        if (action is TasksAction.SelectTab) {
                            activeTab = action.tab
                            uiState = build()
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("定时助手 (1)").performClick()
        composeRule.onNodeWithText("我的定时助手 (1)").assertIsDisplayed()
        composeRule.onNodeWithText("每日科技早报").assertIsDisplayed()

        composeRule.onNodeWithText("今日动态").performClick()
        assertEquals(MissionTab.INBOX, activeTab)
    }

    @Test
    fun createScheduledTaskSheetValidatesBlankFieldsAndSavesIntervalTask() {
        var showCreateSheet = false
        val savedRequests = mutableListOf<TasksAction.SaveScheduledTask>()
        fun build() = deriveTasksUiState(
            tasks = emptyList(),
            inboxItems = emptyList(),
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = MissionTab.INBOX,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = showCreateSheet,
            editingTask = null,
            pendingDeleteTask = null,
        )
        var uiState by mutableStateOf(build())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        when (action) {
                            TasksAction.OpenCreateSheet -> showCreateSheet = true
                            TasksAction.DismissTaskSheet -> showCreateSheet = false
                            is TasksAction.SaveScheduledTask -> {
                                savedRequests += action
                                showCreateSheet = false
                            }
                            else -> Unit
                        }
                        uiState = build()
                    },
                )
            }
        }

        composeRule.onNodeWithText("新建").performClick()
        composeRule.onNodeWithText("新建定时助手任务").assertIsDisplayed()

        composeRule.onNodeWithText("创建并启用定时任务").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("请填写任务名称。").assertIsDisplayed()

        composeRule.onNodeWithTag("task_sheet_title").performTextInput("午间行业快讯")
        composeRule.onNodeWithTag("task_sheet_prompt").performTextInput("搜索午间热点并提炼 3 条要点")
        composeRule.onNodeWithText("每 N 小时").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("每 6 小时").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("创建并启用定时任务").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(1, savedRequests.size)
        assertEquals("午间行业快讯", savedRequests.single().title)
        assertEquals(ScheduleKind.INTERVAL_HOURS, savedRequests.single().kind)
        assertEquals(6, savedRequests.single().intervalHours)
    }

    @Test
    fun schedulesTabTemplateButtonDispatchesApplyTemplate() {
        val applied = mutableListOf<BotTemplate>()
        val uiState = deriveTasksUiState(
            tasks = emptyList(),
            inboxItems = emptyList(),
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = MissionTab.SCHEDULES,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = null,
        )

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        if (action is TasksAction.ApplyTemplate) applied += action.template
                    },
                )
            }
        }

        composeRule.onNodeWithText(BUILTIN_TEMPLATES.first().title).assertIsDisplayed()
        composeRule.onAllNodesWithText("一键添加")[0].performClick()
        assertEquals(listOf(BUILTIN_TEMPLATES.first()), applied)
    }

    @Test
    fun deleteScheduledTaskRequiresConfirmationDialog() {
        val now = System.currentTimeMillis()
        var tasks = listOf(sampleTask(now))
        var pendingDelete: ScheduledTask? = null
        val deletedIds = mutableListOf<String>()

        fun build() = deriveTasksUiState(
            tasks = tasks,
            inboxItems = emptyList(),
            chatRuntime = IDLE_CHAT_RUNTIME_STATUS,
            speakingItemId = null,
            activeTab = MissionTab.SCHEDULES,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = pendingDelete,
        )
        var uiState by mutableStateOf(build())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                TasksScreenContent(
                    state = uiState,
                    toast = null,
                    activity = null,
                    onBack = {},
                    onOpenConversation = {},
                    onAction = { action ->
                        when (action) {
                            is TasksAction.RequestDeleteTask -> pendingDelete = action.task
                            TasksAction.CancelDeleteTask -> pendingDelete = null
                            TasksAction.ConfirmDeleteTask -> {
                                pendingDelete?.let { target ->
                                    deletedIds += target.id
                                    tasks = tasks.filterNot { it.id == target.id }
                                }
                                pendingDelete = null
                            }
                            else -> Unit
                        }
                        uiState = build()
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("删除定时任务").performClick()
        composeRule.onNodeWithText("删除定时助手？").assertIsDisplayed()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.onNodeWithText("删除定时助手？").assertDoesNotExist()
        assertEquals(1, tasks.size)

        composeRule.onNodeWithContentDescription("删除定时任务").performClick()
        composeRule.onNodeWithText("确认删除").performClick()
        assertEquals(listOf("sched_0000000000000001"), deletedIds)
        composeRule.onNodeWithText("还没有定时任务").assertIsDisplayed()
    }

    private fun sampleTask(now: Long): ScheduledTask = ScheduledTask(
        id = "sched_0000000000000001",
        title = "每日科技早报",
        prompt = "检索并总结今日 AI 科技动态",
        scheduleKind = ScheduleKind.DAILY,
        hour = 8,
        minute = 30,
        intervalHours = 4,
        enabled = true,
        createdAtMillis = now - 10_000L,
        nextRunAtMillis = now + 3_600_000L,
    )
}
