package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
import androidx.compose.runtime.Immutable
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask

internal enum class MissionTab { INBOX, SCHEDULES }

internal enum class InboxFilter(val label: String) {
    PENDING("待处理"),
    TODAY("今天"),
    ALL("全部"),
}

@Immutable
internal data class BotTemplate(
    val title: String,
    val subtitle: String,
    val prompt: String,
    val kind: ScheduleKind,
    val hour: Int,
    val minute: Int,
    val intervalHours: Int = 4,
)

internal val BUILTIN_TEMPLATES: List<BotTemplate> = listOf(
    BotTemplate(
        title = "每日 AI 与科技早报",
        subtitle = "每天 08:30 · 联网检索近 24 小时要闻",
        prompt = "请使用联网搜索，整理最近 24 小时最值得关注的 5 条 AI 与科技行业动态。每条包含简短标题、核心要点和参考来源链接，用清晰易读的 Markdown 输出。",
        kind = ScheduleKind.DAILY,
        hour = 8,
        minute = 30,
    ),
    BotTemplate(
        title = "热点资讯巡检",
        subtitle = "每 4 小时 · 跟踪科技与行业新变化",
        prompt = "请联网检索当前最新的 AI 大模型与移动生态热点，提炼 3 条最新进展或发布动态，若无重大新变化请简明说明。",
        kind = ScheduleKind.INTERVAL_HOURS,
        hour = 9,
        minute = 0,
        intervalHours = 4,
    ),
    BotTemplate(
        title = "晚间复盘与明日待办",
        subtitle = "每天 21:30 · 结合记忆与文件生成计划",
        prompt = "请先查看我的工作区文件（如有待办或笔记请读取），结合我的个人偏好记忆，为我整理今天的简短复盘和明天最值得优先推进的 3 项行动计划。",
        kind = ScheduleKind.DAILY,
        hour = 21,
        minute = 30,
    ),
)

internal val IDLE_CHAT_RUNTIME_STATUS = ChatRuntimeStatus(
    phase = ChatPhase.IDLE,
    conversationId = null,
    taskId = null,
    streamingText = "",
    pendingApproval = null,
    activeTools = emptyList(),
    rounds = 0,
    outputTokens = 0L,
    code = null,
    errorMessage = null,
    latestPreviewUri = null,
)

private val ACTIVE_CHAT_PHASES = setOf(
    ChatPhase.STREAMING,
    ChatPhase.TOOL_EXECUTING,
    ChatPhase.WAITING_APPROVAL,
)

@Immutable
internal data class TasksUiState(
    val tasks: List<ScheduledTask> = emptyList(),
    val inboxItems: List<AgentInboxItem> = emptyList(),
    val filteredInbox: List<AgentInboxItem> = emptyList(),
    val chatRuntime: ChatRuntimeStatus = IDLE_CHAT_RUNTIME_STATUS,
    val speakingItemId: String? = null,
    val activeTab: MissionTab = MissionTab.INBOX,
    val inboxFilter: InboxFilter = InboxFilter.PENDING,
    val showCreateSheet: Boolean = false,
    val editingTask: ScheduledTask? = null,
    val pendingDeleteTask: ScheduledTask? = null,
    val isActiveTurn: Boolean = false,
    val unreadCount: Int = 0,
    val pendingCount: Int = 0,
    val doneCount: Int = 0,
    val todayCount: Int = 0,
    val enabledTaskCount: Int = 0,
    val nextTask: ScheduledTask? = null,
)

internal sealed interface TasksAction {
    data class SelectTab(val tab: MissionTab) : TasksAction
    data class SelectInboxFilter(val filter: InboxFilter) : TasksAction
    data object OpenCreateSheet : TasksAction
    data class OpenEditSheet(val task: ScheduledTask) : TasksAction
    data object DismissTaskSheet : TasksAction
    data class RequestDeleteTask(val task: ScheduledTask) : TasksAction
    data object CancelDeleteTask : TasksAction
    data object ConfirmDeleteTask : TasksAction
    data class DecideApproval(val requestNonce: String, val approve: Boolean) : TasksAction
    data object CancelActiveTurn : TasksAction
    data object MarkAllInboxRead : TasksAction
    data object ClearDoneInbox : TasksAction
    data class OpenInboxItem(val item: AgentInboxItem) : TasksAction
    data class ToggleInboxDone(val item: AgentInboxItem) : TasksAction
    data class DeleteInboxItem(val itemId: String) : TasksAction
    data class ToggleSpeakInboxItem(val item: AgentInboxItem) : TasksAction
    data class ToggleScheduledTask(val task: ScheduledTask, val enabled: Boolean) : TasksAction
    data class RunScheduledTaskNow(val taskId: String, val activity: Activity?) : TasksAction
    data class ApplyTemplate(val template: BotTemplate) : TasksAction
    data class SaveScheduledTask(
        val title: String,
        val prompt: String,
        val kind: ScheduleKind,
        val hour: Int,
        val minute: Int,
        val intervalHours: Int,
    ) : TasksAction
}

internal sealed interface TasksUiEffect {
    data class ShowToast(val message: String) : TasksUiEffect
    data class OpenConversation(val conversationId: String) : TasksUiEffect
}

/**
 * Pure UDF state derivation computing KPI counters, next scheduled run preview,
 * and filtered inbox feed from immutable repository snapshots and local UI selection.
 */
internal fun deriveTasksUiState(
    tasks: List<ScheduledTask>,
    inboxItems: List<AgentInboxItem>,
    chatRuntime: ChatRuntimeStatus,
    speakingItemId: String?,
    activeTab: MissionTab,
    inboxFilter: InboxFilter,
    showCreateSheet: Boolean,
    editingTask: ScheduledTask?,
    pendingDeleteTask: ScheduledTask?,
    isSameLocalDay: (Long) -> Boolean = { AgentInboxCodec.isSameLocalDay(it) },
): TasksUiState {
    val unreadCount = inboxItems.count { it.status == InboxItemStatus.UNREAD }
    val pendingCount = inboxItems.count { it.status != InboxItemStatus.DONE }
    val doneCount = inboxItems.count { it.status == InboxItemStatus.DONE }
    val todayCount = inboxItems.count { isSameLocalDay(it.createdAtMillis) }
    val enabledTaskCount = tasks.count { it.enabled }
    val nextTask = tasks
        .filter { it.enabled && it.nextRunAtMillis > 0L }
        .minByOrNull { it.nextRunAtMillis }
    val filteredInbox = when (inboxFilter) {
        InboxFilter.PENDING -> inboxItems.filter { it.status != InboxItemStatus.DONE }
        InboxFilter.TODAY -> inboxItems.filter { isSameLocalDay(it.createdAtMillis) }
        InboxFilter.ALL -> inboxItems
    }
    return TasksUiState(
        tasks = tasks,
        inboxItems = inboxItems,
        filteredInbox = filteredInbox,
        chatRuntime = chatRuntime,
        speakingItemId = speakingItemId,
        activeTab = activeTab,
        inboxFilter = inboxFilter,
        showCreateSheet = showCreateSheet,
        editingTask = editingTask,
        pendingDeleteTask = pendingDeleteTask,
        isActiveTurn = chatRuntime.phase in ACTIVE_CHAT_PHASES,
        unreadCount = unreadCount,
        pendingCount = pendingCount,
        doneCount = doneCount,
        todayCount = todayCount,
        enabledTaskCount = enabledTaskCount,
        nextTask = nextTask,
    )
}
