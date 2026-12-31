package io.github.kkkhs.pocketrun.core.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.AgentForegroundService
import io.github.kkkhs.pocketrun.LiveScreenPhase
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal data class ScheduledNotificationContext(
    val conversationId: String?,
    val title: String,
    val isBackground: Boolean,
)

/** Narrow sink driving Android's foreground service notifications so coordination is pure-JVM testable. */
internal interface ForegroundNotificationSink {
    fun showChatOngoing(
        title: String,
        body: String,
        steps: Int = 0,
        approvalNonce: String? = null,
        approvalSummary: String? = null,
    )

    fun showLiveScreen(
        title: String,
        body: String,
        withMicrophone: Boolean,
    )

    fun stop(
        notifyDone: Boolean = false,
        title: String = "",
        body: String = "",
        conversationId: String? = null,
    )
}

internal class AndroidForegroundNotificationSink(
    private val context: Context,
) : ForegroundNotificationSink {
    override fun showChatOngoing(
        title: String,
        body: String,
        steps: Int,
        approvalNonce: String?,
        approvalSummary: String?,
    ) {
        AgentForegroundService.update(
            context = context,
            title = title,
            body = body,
            steps = steps,
            approvalNonce = approvalNonce,
            approvalSummary = approvalSummary,
        )
    }

    override fun showLiveScreen(title: String, body: String, withMicrophone: Boolean) {
        AgentForegroundService.startLiveScreen(
            context = context,
            title = title,
            body = body,
            withMicrophone = withMicrophone,
        )
    }

    override fun stop(
        notifyDone: Boolean,
        title: String,
        body: String,
        conversationId: String?,
    ) {
        AgentForegroundService.stop(
            context = context,
            notifyDone = notifyDone,
            title = title,
            body = body,
            conversationId = conversationId,
        )
    }
}

/**
 * Single coordinator observing both chat runtime state and live-screen session state to drive
 * [AgentForegroundService] without cross-controller mutable flags.
 */
internal class ForegroundNotificationCoordinator(
    private val chatRuntime: StateFlow<ChatRuntimeStatus>,
    private val liveState: StateFlow<LiveScreenUiState>,
    private val inForeground: StateFlow<Boolean>,
    private val sink: ForegroundNotificationSink,
    private val activeToolHint: StateFlow<String?> = MutableStateFlow(null),
    private val scheduledContextProvider: () -> ScheduledNotificationContext? = { null },
    private val hasMicPermission: () -> Boolean = { false },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Closeable {
    private val lock = Any()
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private var liveNotificationActive = false
    private var chatNotificationActive = false
    private var lastLiveKey: LiveNotificationKey? = null
    private var lastChatKey: ChatNotificationKey? = null

    private data class LiveNotificationKey(
        val phase: LiveScreenPhase,
        val stageLabel: String,
        val captionText: String,
        val withMic: Boolean,
    )

    private data class ChatNotificationKey(
        val phase: ChatPhase,
        val conversationId: String?,
        val steps: Int,
        val toolHint: String?,
        val approvalNonce: String?,
        val approvalSummary: String?,
        val errorMessage: String?,
        val scheduledTitle: String?,
    )

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            liveState.collect { live ->
                synchronized(lock) { handleLiveStateLocked(live) }
            }
        }
        scope.launch {
            chatRuntime.collect { status ->
                synchronized(lock) { handleChatStateLocked(status, activeToolHint.value) }
            }
        }
        scope.launch {
            activeToolHint.collect { toolHint ->
                synchronized(lock) {
                    val status = chatRuntime.value
                    if (status.phase == ChatPhase.TOOL_EXECUTING) {
                        handleChatStateLocked(status, toolHint)
                    }
                }
            }
        }
    }

    private fun handleLiveStateLocked(live: LiveScreenUiState) {
        if (live.active) {
            val withMic = live.phase == LiveScreenPhase.LISTENING && hasMicPermission()
            val key = LiveNotificationKey(live.phase, live.stageLabel, live.captionText, withMic)
            if (liveNotificationActive && key == lastLiveKey) return
            liveNotificationActive = true
            chatNotificationActive = false
            lastLiveKey = key
            lastChatKey = null
            sink.showLiveScreen(
                title = "PocketRun · ${live.stageLabel}",
                body = live.captionText.ifBlank { "实时看屏运行中 · 点停止可随时退出" },
                withMicrophone = withMic,
            )
            return
        }
        if (liveNotificationActive) {
            liveNotificationActive = false
            lastLiveKey = null
            val currentChat = chatRuntime.value
            if (isActiveChatPhase(currentChat.phase)) {
                lastChatKey = null
                handleChatStateLocked(currentChat, activeToolHint.value)
            } else {
                chatNotificationActive = false
                lastChatKey = null
                sink.stop(notifyDone = false)
            }
        }
    }

    private fun handleChatStateLocked(status: ChatRuntimeStatus, toolHint: String?) {
        // Live screen owns the foreground notification while active; suppress chat updates/stops.
        if (liveState.value.active) return

        val scheduled = scheduledContextProvider()?.takeIf { ctx ->
            ctx.conversationId == null || status.conversationId == null || ctx.conversationId == status.conversationId
        }
        val runningTitle = if (scheduled != null) "定时助手「${scheduled.title}」" else "PocketRun 正在运行"
        val stepsCount = status.activeTools.size
        val effectiveTool = toolHint ?: status.activeTools.lastOrNull()?.tool
        val pending = status.pendingApproval
        val key = ChatNotificationKey(
            phase = status.phase,
            conversationId = status.conversationId,
            steps = stepsCount,
            toolHint = if (status.phase == ChatPhase.TOOL_EXECUTING) effectiveTool else null,
            approvalNonce = pending?.requestNonce,
            approvalSummary = pending?.argumentsSummary,
            errorMessage = status.errorMessage,
            scheduledTitle = scheduled?.title,
        )
        if (key == lastChatKey) return

        val isBackground = !inForeground.value
        when (status.phase) {
            ChatPhase.STREAMING -> {
                lastChatKey = key
                chatNotificationActive = true
                val body = if (stepsCount > 0) "已完成 $stepsCount 步，正在整理回复…" else "正在思考并生成回复…"
                sink.showChatOngoing(title = runningTitle, body = body, steps = stepsCount)
            }
            ChatPhase.TOOL_EXECUTING -> {
                lastChatKey = key
                chatNotificationActive = true
                val action = formatToolAction(effectiveTool, stepsCount)
                sink.showChatOngoing(title = runningTitle, body = action, steps = stepsCount)
            }
            ChatPhase.WAITING_APPROVAL -> {
                lastChatKey = key
                chatNotificationActive = true
                val summary = if (pending != null) {
                    "${pending.tool} · ${pending.argumentsSummary.ifBlank { pending.target }}"
                } else {
                    "点击返回 PocketRun 确认下一步操作"
                }
                sink.showChatOngoing(
                    title = "需要你的确认",
                    body = summary,
                    steps = stepsCount,
                    approvalNonce = pending?.requestNonce,
                    approvalSummary = summary,
                )
            }
            ChatPhase.COMPLETED -> {
                lastChatKey = key
                chatNotificationActive = false
                val preview = status.streamingText.replace('\n', ' ').trim().take(100)
                val doneTitle = if (scheduled != null) "定时简报「${scheduled.title}」已送达" else "PocketRun 任务已完成"
                sink.stop(
                    notifyDone = isBackground || scheduled?.isBackground == true,
                    title = doneTitle,
                    body = preview.ifBlank { "点击查看回复详情" },
                    conversationId = status.conversationId,
                )
            }
            ChatPhase.FAILED, ChatPhase.BUDGET_EXHAUSTED -> {
                lastChatKey = key
                chatNotificationActive = false
                val failTitle = if (scheduled != null) "定时任务「${scheduled.title}」未完成" else "任务已暂停"
                sink.stop(
                    notifyDone = isBackground || scheduled?.isBackground == true,
                    title = failTitle,
                    body = status.errorMessage.orEmpty().take(60).ifBlank { "点击返回查看原因" },
                    conversationId = status.conversationId,
                )
            }
            ChatPhase.CANCELLED, ChatPhase.CLOSED, ChatPhase.IDLE -> {
                lastChatKey = key
                if (chatNotificationActive) {
                    chatNotificationActive = false
                    sink.stop(notifyDone = false)
                }
            }
        }
    }

    override fun close() {
        scope.cancel()
        synchronized(lock) {
            if (liveNotificationActive || chatNotificationActive) {
                liveNotificationActive = false
                chatNotificationActive = false
                lastLiveKey = null
                lastChatKey = null
                runCatching { sink.stop(notifyDone = false) }
            }
        }
    }

    companion object {
        private fun isActiveChatPhase(phase: ChatPhase): Boolean = phase in setOf(
            ChatPhase.STREAMING,
            ChatPhase.TOOL_EXECUTING,
            ChatPhase.WAITING_APPROVAL,
        )

        private fun formatToolAction(toolName: String?, stepsCount: Int): String = when {
            toolName?.startsWith("web.") == true -> "正在联网检索最新信息…"
            toolName?.startsWith("schedule.") == true -> "正在配置定时助手任务…"
            toolName?.startsWith("app.") == true -> "正在手机分身中操作应用…"
            toolName?.startsWith("workspace.") == true -> "正在处理你的文件…"
            toolName?.startsWith("linux.") == true -> "正在执行本机任务…"
            else -> "正在执行第 ${stepsCount + 1} 步操作…"
        }

        fun hasRecordAudioPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }
}
