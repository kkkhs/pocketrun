package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.VoiceReadAloudController
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.domain.mission.ScheduledTaskRunner
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow chat/run execution contract for pure-JVM testing of [TasksViewModel]. */
internal interface TasksChatPort {
    val chatRuntime: StateFlow<ChatRuntimeStatus>
    suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean
    suspend fun cancelChatTurn()
    suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String
}

internal class CoordinatorTasksChatPort(
    private val chatCoordinator: ChatSessionCoordinator,
    private val scheduledTaskRunner: ScheduledTaskRunner,
) : TasksChatPort {
    override val chatRuntime: StateFlow<ChatRuntimeStatus>
        get() = chatCoordinator.chatRuntime

    override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean =
        chatCoordinator.decideApproval(requestNonce, approve)

    override suspend fun cancelChatTurn() {
        chatCoordinator.cancelChatTurn()
    }

    override suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String =
        scheduledTaskRunner.runScheduledTaskNow(taskId, activity)
}

/** Narrow read-aloud contract for pure-JVM testing of [TasksViewModel]. */
internal interface TasksSpeechPort {
    val speakingItemId: StateFlow<String?>
    fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit)
}

internal class VoiceTasksSpeechPort(
    private val voiceReadAloud: VoiceReadAloudController,
) : TasksSpeechPort {
    override val speakingItemId: StateFlow<String?>
        get() = voiceReadAloud.speakingItemId

    override fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit) {
        voiceReadAloud.toggleSpeak(itemId, markdownText, onUnavailable)
    }
}

private data class TasksLocalState(
    val activeTab: MissionTab = MissionTab.INBOX,
    val inboxFilter: InboxFilter = InboxFilter.PENDING,
    val showCreateSheet: Boolean = false,
    val editingTask: ScheduledTask? = null,
    val pendingDeleteTask: ScheduledTask? = null,
)

/**
 * UDF ViewModel driving Today's Inbox and Scheduled Automations.
 */
internal class TasksViewModel(
    private val missionRepository: MissionRepository,
    private val chatPort: TasksChatPort,
    private val speechPort: TasksSpeechPort,
    private val isSameLocalDay: (Long) -> Boolean = { AgentInboxCodec.isSameLocalDay(it) },
    private val formatNextRunLabel: (ScheduledTask) -> String = { ScheduledTaskClock.formatNextRunLabel(it) },
) : ViewModel() {
    private val localState = MutableStateFlow(TasksLocalState())

    private val _effects = Channel<TasksUiEffect>(Channel.BUFFERED)
    val effects: Flow<TasksUiEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<TasksUiState> = combine(
        missionRepository.scheduledTasks,
        missionRepository.inboxItems,
        chatPort.chatRuntime,
        speechPort.speakingItemId,
        localState,
    ) { tasks, inboxItems, chatRuntime, speakingId, local ->
        deriveTasksUiState(
            tasks = tasks,
            inboxItems = inboxItems,
            chatRuntime = chatRuntime,
            speakingItemId = speakingId,
            activeTab = local.activeTab,
            inboxFilter = local.inboxFilter,
            showCreateSheet = local.showCreateSheet,
            editingTask = local.editingTask,
            pendingDeleteTask = local.pendingDeleteTask,
            isSameLocalDay = isSameLocalDay,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = deriveTasksUiState(
            tasks = missionRepository.scheduledTasks.value,
            inboxItems = missionRepository.inboxItems.value,
            chatRuntime = chatPort.chatRuntime.value,
            speakingItemId = speechPort.speakingItemId.value,
            activeTab = MissionTab.INBOX,
            inboxFilter = InboxFilter.PENDING,
            showCreateSheet = false,
            editingTask = null,
            pendingDeleteTask = null,
            isSameLocalDay = isSameLocalDay,
        ),
    )

    fun onAction(action: TasksAction) {
        when (action) {
            is TasksAction.SelectTab -> localState.update { it.copy(activeTab = action.tab) }
            is TasksAction.SelectInboxFilter -> localState.update { it.copy(inboxFilter = action.filter) }
            TasksAction.OpenCreateSheet -> localState.update { it.copy(showCreateSheet = true, editingTask = null) }
            is TasksAction.OpenEditSheet -> localState.update { it.copy(editingTask = action.task, showCreateSheet = false) }
            TasksAction.DismissTaskSheet -> localState.update { it.copy(showCreateSheet = false, editingTask = null) }
            is TasksAction.RequestDeleteTask -> localState.update { it.copy(pendingDeleteTask = action.task) }
            TasksAction.CancelDeleteTask -> localState.update { it.copy(pendingDeleteTask = null) }
            TasksAction.ConfirmDeleteTask -> confirmDeleteTask()
            is TasksAction.DecideApproval -> decideApproval(action.requestNonce, action.approve)
            TasksAction.CancelActiveTurn -> cancelActiveTurn()
            TasksAction.MarkAllInboxRead -> markAllInboxRead()
            TasksAction.ClearDoneInbox -> clearDoneInbox()
            is TasksAction.OpenInboxItem -> openInboxItem(action.item)
            is TasksAction.ToggleInboxDone -> toggleInboxDone(action.item)
            is TasksAction.DeleteInboxItem -> deleteInboxItem(action.itemId)
            is TasksAction.ToggleSpeakInboxItem -> toggleSpeak(action.item)
            is TasksAction.ToggleScheduledTask -> toggleScheduledTask(action.task, action.enabled)
            is TasksAction.RunScheduledTaskNow -> runScheduledTaskNow(action.taskId, action.activity)
            is TasksAction.ApplyTemplate -> applyTemplate(action.template)
            is TasksAction.SaveScheduledTask -> saveScheduledTask(action)
        }
    }

    private fun confirmDeleteTask() {
        val target = localState.value.pendingDeleteTask ?: return
        localState.update { it.copy(pendingDeleteTask = null) }
        viewModelScope.launch {
            runCatching { missionRepository.deleteScheduledTask(target.id) }
                .onSuccess { emitToast("已删除「${target.title}」") }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun decideApproval(requestNonce: String, approve: Boolean) {
        viewModelScope.launch {
            runCatching { chatPort.decideApproval(requestNonce, approve) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun cancelActiveTurn() {
        viewModelScope.launch {
            runCatching { chatPort.cancelChatTurn() }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun markAllInboxRead() {
        viewModelScope.launch {
            runCatching { missionRepository.markAllInboxRead() }
                .onFailure { if (it is CancellationException) throw it }
            emitToast("已全部标为已读")
        }
    }

    private fun clearDoneInbox() {
        viewModelScope.launch {
            runCatching { missionRepository.clearDoneInboxItems() }
                .onFailure { if (it is CancellationException) throw it }
            emitToast("已清理已处理动态")
        }
    }

    private fun openInboxItem(item: AgentInboxItem) {
        if (item.status == InboxItemStatus.UNREAD) {
            viewModelScope.launch {
                runCatching { missionRepository.markInboxItemStatus(item.id, InboxItemStatus.READ) }
                    .onFailure { if (it is CancellationException) throw it }
            }
        }
        val convId = item.conversationId
        if (!convId.isNullOrBlank()) {
            _effects.trySend(TasksUiEffect.OpenConversation(convId))
        }
    }

    private fun toggleInboxDone(item: AgentInboxItem) {
        val next = if (item.status == InboxItemStatus.DONE) InboxItemStatus.READ else InboxItemStatus.DONE
        viewModelScope.launch {
            runCatching { missionRepository.markInboxItemStatus(item.id, next) }
                .onFailure { if (it is CancellationException) throw it }
            emitToast(if (next == InboxItemStatus.DONE) "已标为已处理" else "已移回待处理")
        }
    }

    private fun deleteInboxItem(itemId: String) {
        viewModelScope.launch {
            runCatching { missionRepository.deleteInboxItem(itemId) }
                .onFailure { if (it is CancellationException) throw it }
            emitToast("已移除该动态")
        }
    }

    private fun toggleSpeak(item: AgentInboxItem) {
        val text = "${item.title}。${item.summary}"
        speechPort.toggleSpeak(item.id, text) { err -> emitToast(err) }
    }

    private fun toggleScheduledTask(task: ScheduledTask, enabled: Boolean) {
        viewModelScope.launch {
            runCatching { missionRepository.toggleScheduledTask(task.id, enabled) }
                .onSuccess {
                    emitToast(if (enabled) "已开启「${task.title}」" else "已暂停「${task.title}」")
                }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun runScheduledTaskNow(taskId: String, activity: Activity?) {
        viewModelScope.launch {
            runCatching { chatPort.runScheduledTaskNow(taskId, activity) }
                .onSuccess { convId -> _effects.trySend(TasksUiEffect.OpenConversation(convId)) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    emitToast(err.message ?: "启动失败")
                }
        }
    }

    private fun applyTemplate(template: BotTemplate) {
        viewModelScope.launch {
            runCatching {
                missionRepository.createScheduledTask(
                    title = template.title,
                    prompt = template.prompt,
                    scheduleKind = template.kind,
                    hour = template.hour,
                    minute = template.minute,
                    intervalHours = template.intervalHours,
                )
            }.onSuccess { created ->
                emitToast("已启用，下次执行：${formatNextRunLabel(created)}")
            }.onFailure { err ->
                if (err is CancellationException) throw err
                emitToast(err.message ?: "创建失败")
            }
        }
    }

    private fun saveScheduledTask(action: TasksAction.SaveScheduledTask) {
        val currentEdit = localState.value.editingTask
        viewModelScope.launch {
            if (currentEdit != null) {
                runCatching {
                    missionRepository.updateScheduledTask(
                        taskId = currentEdit.id,
                        title = action.title,
                        prompt = action.prompt,
                        scheduleKind = action.kind,
                        hour = action.hour,
                        minute = action.minute,
                        intervalHours = action.intervalHours,
                    )
                }.onSuccess { updated ->
                    localState.update { it.copy(editingTask = null) }
                    emitToast("已更新「${updated.title}」· 下次：${formatNextRunLabel(updated)}")
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    emitToast(err.message ?: "更新失败")
                }
            } else {
                runCatching {
                    missionRepository.createScheduledTask(
                        title = action.title,
                        prompt = action.prompt,
                        scheduleKind = action.kind,
                        hour = action.hour,
                        minute = action.minute,
                        intervalHours = action.intervalHours,
                    )
                }.onSuccess { created ->
                    localState.update { it.copy(showCreateSheet = false, activeTab = MissionTab.SCHEDULES) }
                    emitToast("已创建，下次执行：${formatNextRunLabel(created)}")
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    emitToast(err.message ?: "创建失败")
                }
            }
        }
    }

    private fun emitToast(message: String) {
        _effects.trySend(TasksUiEffect.ShowToast(message))
    }
}
