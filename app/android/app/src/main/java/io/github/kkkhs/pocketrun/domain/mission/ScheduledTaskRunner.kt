package io.github.kkkhs.pocketrun.domain.mission

import android.app.Activity
import io.github.kkkhs.pocketrun.core.system.ScheduledNotificationContext
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Narrow chat execution contract used by [ScheduledTaskRunner] to start and restore scheduled turns. */
internal interface ScheduledChatExecutor {
    fun isTurnActive(): Boolean
    fun currentApprovalMode(): ChatApprovalMode
    fun overrideEngineApprovalMode(mode: ChatApprovalMode)
    suspend fun createScheduledConversation(title: String): ChatConversation
    suspend fun sendScheduledTurn(
        conversationId: String,
        prompt: String,
        activity: Activity?,
    ): ChatRuntimeStatus
}

/**
 * Serialized runner executing due or manually triggered [io.github.kkkhs.pocketrun.taskhost.ScheduledTask]s,
 * temporarily escalating `ASK_SENSITIVE` to `AUTO_SAFE` during scheduled execution, and delivering
 * completion summaries into Today's Inbox.
 */
internal class ScheduledTaskRunner(
    private val missionRepository: MissionRepository,
    private val modelRepository: ModelConfigRepository,
    private val chatExecutor: ScheduledChatExecutor,
    private val stopForegroundWhenIdle: () -> Unit = {},
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val turnTimeoutMillis: Long = DEFAULT_TURN_TIMEOUT_MS,
) {
    private val startMutex = Mutex()
    @Volatile private var activeScheduledRun: ActiveScheduledRun? = null
    @Volatile private var lastNotificationContext: ScheduledNotificationContext? = null

    private data class ActiveScheduledRun(
        val taskId: String,
        val conversationId: String,
        val title: String,
        val previousApprovalMode: ChatApprovalMode,
        val isBackground: Boolean,
        val completion: CompletableDeferred<ChatRuntimeStatus>,
    )

    fun currentNotificationContext(): ScheduledNotificationContext? =
        activeScheduledRun?.let {
            ScheduledNotificationContext(
                conversationId = it.conversationId,
                title = it.title,
                isBackground = it.isBackground,
            )
        } ?: lastNotificationContext

    suspend fun runScheduledTaskNow(taskId: String, activity: Activity?): String {
        val started = startScheduledTask(taskId = taskId, isBackground = false, activity = activity)
        return started.first
    }

    suspend fun runDueScheduledTasks(triggerTaskId: String?) {
        modelRepository.seedIfNeeded()
        missionRepository.refreshScheduledTasks(syncAlarm = false)
        val now = nowMillis()
        val all = missionRepository.listScheduledTasks()
        val target = triggerTaskId?.let { id -> all.firstOrNull { it.id == id && it.enabled } }
        val due = all.filter { it.enabled && it.nextRunAtMillis in 1..(now + DUE_WINDOW_GRACE_MS) }
            .sortedBy { it.nextRunAtMillis }
        val dueIds = buildList {
            if (target != null) add(target.id)
            due.forEach { if (it.id !in this) add(it.id) }
        }
        if (dueIds.isEmpty()) {
            missionRepository.refreshScheduledTasks(syncAlarm = true)
            stopForegroundWhenIdle()
            return
        }
        for (taskId in dueIds) {
            val started = runCatching {
                startScheduledTask(taskId = taskId, isBackground = true, activity = null)
            }.getOrNull() ?: continue
            withTimeoutOrNull(turnTimeoutMillis) { started.second.await() }
        }
        missionRepository.refreshScheduledTasks(syncAlarm = true)
    }

    /**
     * Handles terminal chat turn completion when the turn belongs to an active scheduled run.
     * Returns `true` if handled as a scheduled run, `false` otherwise.
     */
    suspend fun onChatTurnSettled(
        status: ChatRuntimeStatus,
        conversation: ChatConversation?,
    ): Boolean {
        val scheduled = activeScheduledRun ?: return false
        if (status.conversationId != null && status.conversationId != scheduled.conversationId) {
            return false
        }
        activeScheduledRun = null
        chatExecutor.overrideEngineApprovalMode(scheduled.previousApprovalMode)
        val lastAssistant = conversation?.messages?.lastOrNull { it.role == "assistant" }
        val assistantReply = lastAssistant?.text.orEmpty()
        val summary = when (status.phase) {
            ChatPhase.COMPLETED -> assistantReply.ifBlank { "已完成定时任务" }
            ChatPhase.CANCELLED -> "任务已取消"
            else -> status.errorMessage.orEmpty().ifBlank { "执行未完成（${status.code ?: status.phase.name}）" }
        }
        runCatching {
            missionRepository.recordScheduledTaskCompletion(
                taskId = scheduled.taskId,
                succeeded = status.phase == ChatPhase.COMPLETED,
                summary = summary,
                conversationId = status.conversationId ?: scheduled.conversationId,
            )
        }
        runCatching {
            val webHits = lastAssistant?.tools?.count { it.tool == "web.search" || it.tool == "web.fetch" } ?: 0
            val entry = AgentInboxItem(
                id = AgentInboxCodec.newItemId(),
                kind = if (status.phase == ChatPhase.COMPLETED) InboxItemKind.BRIEFING else InboxItemKind.ALERT,
                title = scheduled.title,
                summary = AgentInboxCodec.cleanSummaryPreview(summary),
                conversationId = status.conversationId ?: scheduled.conversationId,
                taskId = scheduled.taskId,
                sourceCount = webHits,
                createdAtMillis = nowMillis(),
                status = InboxItemStatus.UNREAD,
            )
            missionRepository.addInboxItem(entry)
        }
        scheduled.completion.complete(status)
        return true
    }

    private suspend fun startScheduledTask(
        taskId: String,
        isBackground: Boolean,
        activity: Activity?,
    ): Pair<String, CompletableDeferred<ChatRuntimeStatus>> = startMutex.withLock {
        if (chatExecutor.isTurnActive()) {
            throw IllegalStateException("当前已有对话任务正在执行，请等待完成或先取消。")
        }
        val scheduled = missionRepository.getScheduledTask(taskId)
            ?: throw IllegalStateException("定时任务不存在。")
        val credential = modelRepository.loadActiveCredential()
        if (credential == null) {
            missionRepository.recordScheduledTaskCompletion(
                taskId = taskId,
                succeeded = false,
                summary = "未配置模型 API Key，请先在「设置」中保存。",
                conversationId = null,
            )
            throw IllegalStateException("请先在「设置」中保存模型地址、模型名和 API Key。")
        }
        missionRepository.markScheduledTaskRunning(taskId)
        val convTitle = "「定时」${scheduled.title}".take(36)
        val conversation = chatExecutor.createScheduledConversation(convTitle)
        val prevMode = chatExecutor.currentApprovalMode()
        if (prevMode == ChatApprovalMode.ASK_SENSITIVE) {
            chatExecutor.overrideEngineApprovalMode(ChatApprovalMode.AUTO_SAFE)
        }
        val deferred = CompletableDeferred<ChatRuntimeStatus>()
        lastNotificationContext = ScheduledNotificationContext(
            conversationId = conversation.id,
            title = scheduled.title,
            isBackground = isBackground,
        )
        activeScheduledRun = ActiveScheduledRun(
            taskId = scheduled.id,
            conversationId = conversation.id,
            title = scheduled.title,
            previousApprovalMode = prevMode,
            isBackground = isBackground,
            completion = deferred,
        )
        try {
            chatExecutor.sendScheduledTurn(
                conversationId = conversation.id,
                prompt = scheduled.prompt,
                activity = activity,
            )
            conversation.id to deferred
        } catch (error: Throwable) {
            chatExecutor.overrideEngineApprovalMode(prevMode)
            activeScheduledRun = null
            missionRepository.recordScheduledTaskCompletion(
                taskId = scheduled.id,
                succeeded = false,
                summary = error.message.orEmpty().ifBlank { "启动失败" },
                conversationId = conversation.id,
            )
            deferred.completeExceptionally(error)
            throw error
        }
    }

    companion object {
        private const val DUE_WINDOW_GRACE_MS = 90_000L
        private const val DEFAULT_TURN_TIMEOUT_MS = 180_000L
    }
}
