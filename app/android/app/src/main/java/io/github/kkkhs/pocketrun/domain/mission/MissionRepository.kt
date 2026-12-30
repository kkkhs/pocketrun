package io.github.kkkhs.pocketrun.domain.mission

import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AgentInboxStore
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskRepository
import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Narrow inbox persistence contract for pure-JVM testing of [MissionRepository]. */
internal interface AgentInboxStorage : Closeable {
    fun list(): List<AgentInboxItem>
    fun add(item: AgentInboxItem): List<AgentInboxItem>
    fun markStatus(id: String, status: InboxItemStatus): List<AgentInboxItem>
    fun markConversationRead(conversationId: String): List<AgentInboxItem>
    fun markAllRead(): List<AgentInboxItem>
    fun delete(id: String): List<AgentInboxItem>
    fun clearDone(): List<AgentInboxItem>
}

internal class AndroidAgentInboxStorage(
    private val store: AgentInboxStore,
) : AgentInboxStorage {
    override fun list(): List<AgentInboxItem> = store.list()
    override fun add(item: AgentInboxItem): List<AgentInboxItem> = store.add(item)
    override fun markStatus(id: String, status: InboxItemStatus): List<AgentInboxItem> =
        store.markStatus(id, status)
    override fun markConversationRead(conversationId: String): List<AgentInboxItem> =
        store.markConversationRead(conversationId)
    override fun markAllRead(): List<AgentInboxItem> = store.markAllRead()
    override fun delete(id: String): List<AgentInboxItem> = store.delete(id)
    override fun clearDone(): List<AgentInboxItem> = store.clearDone()
    override fun close() = store.close()
}

/**
 * Domain repository unifying ScheduledTasks and AgentInbox items (Today's Inbox).
 */
internal class MissionRepository(
    private val scheduledTaskStore: ScheduledTaskRepository,
    private val inboxStorage: AgentInboxStorage,
    private val onSyncAlarm: (List<ScheduledTask>) -> Unit = {},
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    private val mutex = Mutex()

    private val _scheduledTasks = MutableStateFlow<List<ScheduledTask>>(emptyList())
    val scheduledTasks: StateFlow<List<ScheduledTask>> = _scheduledTasks.asStateFlow()

    private val _inboxItems = MutableStateFlow<List<AgentInboxItem>>(emptyList())
    val inboxItems: StateFlow<List<AgentInboxItem>> = _inboxItems.asStateFlow()

    fun onScheduledTasksChanged(tasks: List<ScheduledTask>) {
        _scheduledTasks.value = tasks
        onSyncAlarm(tasks)
    }

    fun enabledTaskCount(): Int = _scheduledTasks.value.count { it.enabled }

    suspend fun refreshScheduledTasks(syncAlarm: Boolean): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            val tasks = runCatching { scheduledTaskStore.list() }.getOrDefault(emptyList())
            _scheduledTasks.value = tasks
            if (syncAlarm) onSyncAlarm(tasks)
            tasks
        }
    }

    suspend fun listScheduledTasks(): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            scheduledTaskStore.list().also { _scheduledTasks.value = it }
        }
    }

    suspend fun getScheduledTask(taskId: String): ScheduledTask? = withContext(ioDispatcher) {
        mutex.withLock { scheduledTaskStore.get(taskId) }
    }

    suspend fun createScheduledTask(
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask = withContext(ioDispatcher) {
        mutex.withLock {
            val created = scheduledTaskStore.create(
                title = title,
                prompt = prompt,
                scheduleKind = scheduleKind,
                hour = hour,
                minute = minute,
                intervalHours = intervalHours,
                nowMillis = nowMillis(),
            )
            publishScheduledTasksLocked(scheduledTaskStore.list())
            created
        }
    }

    suspend fun toggleScheduledTask(taskId: String, enabled: Boolean): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            val updated = scheduledTaskStore.setEnabled(taskId, enabled, nowMillis())
            publishScheduledTasksLocked(updated)
            updated
        }
    }

    suspend fun updateScheduledTask(
        taskId: String,
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int = 4,
    ): ScheduledTask = withContext(ioDispatcher) {
        mutex.withLock {
            val updated = scheduledTaskStore.update(
                id = taskId,
                title = title,
                prompt = prompt,
                scheduleKind = scheduleKind,
                hour = hour,
                minute = minute,
                intervalHours = intervalHours,
                nowMillis = nowMillis(),
            )
            publishScheduledTasksLocked(scheduledTaskStore.list())
            updated
        }
    }

    suspend fun deleteScheduledTask(taskId: String): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            val updated = scheduledTaskStore.delete(taskId)
            publishScheduledTasksLocked(updated)
            updated
        }
    }

    suspend fun markScheduledTaskRunning(taskId: String): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            val updated = scheduledTaskStore.markRunning(taskId, nowMillis())
            publishScheduledTasksLocked(updated)
            updated
        }
    }

    suspend fun recordScheduledTaskCompletion(
        taskId: String,
        succeeded: Boolean,
        summary: String,
        conversationId: String?,
    ): List<ScheduledTask> = withContext(ioDispatcher) {
        mutex.withLock {
            val updated = scheduledTaskStore.recordCompletion(
                id = taskId,
                succeeded = succeeded,
                summary = summary,
                conversationId = conversationId,
                nowMillis = nowMillis(),
            )
            publishScheduledTasksLocked(updated)
            updated
        }
    }

    suspend fun refreshInbox(): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching { inboxStorage.list() }
                .getOrDefault(emptyList())
                .also { _inboxItems.value = it }
        }
    }

    suspend fun markConversationRead(conversationId: String): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching { inboxStorage.markConversationRead(conversationId) }
                .getOrDefault(_inboxItems.value)
                .also { _inboxItems.value = it }
        }
    }

    suspend fun pinMessageToInbox(
        title: String,
        content: String,
        conversationId: String?,
    ): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            val entry = AgentInboxItem(
                id = AgentInboxCodec.newItemId(),
                kind = InboxItemKind.BRIEFING,
                title = title.ifBlank { "收藏的助手回复" }.take(40),
                summary = AgentInboxCodec.cleanSummaryPreview(content),
                conversationId = conversationId,
                createdAtMillis = nowMillis(),
                status = InboxItemStatus.UNREAD,
            )
            inboxStorage.add(entry).also { _inboxItems.value = it }
        }
    }

    suspend fun addInboxItem(item: AgentInboxItem): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            inboxStorage.add(item).also { _inboxItems.value = it }
        }
    }

    suspend fun markInboxItemStatus(itemId: String, status: InboxItemStatus): List<AgentInboxItem> =
        withContext(ioDispatcher) {
            mutex.withLock {
                inboxStorage.markStatus(itemId, status).also { _inboxItems.value = it }
            }
        }

    suspend fun markAllInboxRead(): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            inboxStorage.markAllRead().also { _inboxItems.value = it }
        }
    }

    suspend fun deleteInboxItem(itemId: String): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            inboxStorage.delete(itemId).also { _inboxItems.value = it }
        }
    }

    suspend fun clearDoneInboxItems(): List<AgentInboxItem> = withContext(ioDispatcher) {
        mutex.withLock {
            inboxStorage.clearDone().also { _inboxItems.value = it }
        }
    }

    suspend fun recordCompletedChatToInbox(
        conversation: ChatConversation,
        assistantMessage: ChatMessage,
        isBackground: Boolean,
    ): List<AgentInboxItem>? = withContext(ioDispatcher) {
        val webHits = assistantMessage.tools.count { it.tool == "web.search" || it.tool == "web.fetch" }
        val wroteFile = assistantMessage.tools.any { it.tool == "workspace.write_file" }
        if (webHits == 0 && !wroteFile && !isBackground) return@withContext null

        val kind = when {
            wroteFile -> InboxItemKind.ARTIFACT
            webHits > 0 -> InboxItemKind.RESEARCH
            else -> InboxItemKind.BRIEFING
        }
        val artifactPath = if (wroteFile) {
            ARTIFACT_PATH_REGEX
                .find(assistantMessage.tools.lastOrNull { it.tool == "workspace.write_file" }?.summary.orEmpty())
                ?.groupValues?.get(1)
        } else {
            null
        }
        val entry = AgentInboxItem(
            id = AgentInboxCodec.newItemId(),
            kind = kind,
            title = conversation.title.ifBlank { if (wroteFile) "新建文件产出" else "联网调研简报" },
            summary = AgentInboxCodec.cleanSummaryPreview(assistantMessage.text.ifBlank { "已完成任务" }),
            conversationId = conversation.id,
            artifactPath = artifactPath,
            sourceCount = webHits,
            createdAtMillis = nowMillis(),
            status = if (isBackground || wroteFile) InboxItemStatus.UNREAD else InboxItemStatus.READ,
        )
        mutex.withLock {
            runCatching { inboxStorage.add(entry).also { _inboxItems.value = it } }.getOrNull()
        }
    }

    private fun publishScheduledTasksLocked(tasks: List<ScheduledTask>) {
        _scheduledTasks.value = tasks
        onSyncAlarm(tasks)
    }

    override fun close() {
        runCatching { (scheduledTaskStore as? Closeable)?.close() }
        runCatching { inboxStorage.close() }
    }

    companion object {
        private val ARTIFACT_PATH_REGEX =
            Regex("([a-zA-Z0-9._/-]+\\.(md|txt|csv|json|py|sh|kt|ts|js))")
    }
}
