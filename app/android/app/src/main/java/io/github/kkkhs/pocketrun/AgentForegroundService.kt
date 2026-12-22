package io.github.kkkhs.pocketrun

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Foreground keep-alive & interactive status-bar progress service while an AI turn is executing.
 * Supports:
 * - Live progress bar + chronometer + step counter in the notification shade
 * - 1-tap "停止" action directly from the notification bar
 * - High-priority "允许执行 / 拒绝" approval actions bound to the exact requestNonce
 */
class AgentForegroundService : Service() {
    private val actionExecutor = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-NotifAction") }
    @Volatile private var startedAtMillis: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        when (intent?.action) {
            ACTION_STOP_LIVE_SCREEN -> {
                val app = application as? MainApplication
                actionExecutor.execute {
                    runCatching { app?.runtime?.liveScreen?.stopSession("已从通知栏停止实时看屏") }
                }
                return START_NOT_STICKY
            }
            ACTION_LIVE_SCREEN -> {
                if (startedAtMillis <= 0L) startedAtMillis = System.currentTimeMillis()
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "PocketRun 实时看屏进行中" }
                val body = intent.getStringExtra(EXTRA_BODY).orEmpty().ifBlank { "悬浮窗运行中 · 点停止可随时退出" }
                val withMic = intent.getBooleanExtra(EXTRA_WITH_MIC, false)
                startForegroundCompat(
                    buildLiveScreenNotification(title, body),
                    withMicrophone = withMic,
                )
                PocketRunTileService.requestRefresh(this)
                return START_NOT_STICKY
            }
            ACTION_CANCEL_TURN -> {
                val app = application as? MainApplication
                actionExecutor.execute {
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            app?.runtime?.agent?.cancelChatTurn()
                        }
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_APPROVE_TOOL, ACTION_REJECT_TOOL -> {
                val nonce = intent.getStringExtra(EXTRA_APPROVAL_NONCE).orEmpty()
                val approve = intent.action == ACTION_APPROVE_TOOL
                manager?.cancel(APPROVAL_ID)
                if (nonce.isNotBlank()) {
                    val app = application as? MainApplication
                    actionExecutor.execute {
                        runCatching {
                            kotlinx.coroutines.runBlocking {
                                app?.runtime?.agent?.decideApproval(nonce, approve)
                            }
                        }
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_RUN_SCHEDULED_TASK -> {
                if (startedAtMillis <= 0L) startedAtMillis = System.currentTimeMillis()
                val taskId = intent.getStringExtra(EXTRA_SCHEDULED_TASK_ID).orEmpty()
                startForegroundCompat(
                    buildOngoingNotification(
                        title = "PocketRun 定时助手启动中",
                        body = "正在唤醒后台定时任务…",
                        steps = 0,
                        waitingApproval = false,
                    ),
                )
                val app = application as? MainApplication
                actionExecutor.execute {
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            app?.runtime?.agent?.runDueScheduledTasks(taskId.ifBlank { null })
                        }
                    }.onFailure {
                        stop(applicationContext, notifyDone = false)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                val notifyDone = intent.getBooleanExtra(EXTRA_NOTIFY_DONE, false)
                val doneTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val doneBody = intent.getStringExtra(EXTRA_BODY).orEmpty()
                val doneConvId = intent.getStringExtra(EXTRA_CONVERSATION_ID).orEmpty().ifBlank { null }
                startedAtMillis = 0L
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                manager?.cancel(ONGOING_ID)
                manager?.cancel(APPROVAL_ID)
                if (notifyDone && doneTitle.isNotBlank() && hasNotificationPermission(this)) {
                    postDoneNotification(doneTitle, doneBody, doneConvId)
                }
                PocketRunTileService.requestRefresh(this)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (startedAtMillis <= 0L) startedAtMillis = System.currentTimeMillis()
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "PocketRun 正在运行" }
                val body = intent?.getStringExtra(EXTRA_BODY).orEmpty().ifBlank { "正在为你处理当前任务…" }
                val steps = intent?.getIntExtra(EXTRA_STEPS, 0) ?: 0
                val approvalNonce = intent?.getStringExtra(EXTRA_APPROVAL_NONCE).orEmpty()
                val approvalSummary = intent?.getStringExtra(EXTRA_APPROVAL_SUMMARY).orEmpty()
                startForegroundCompat(buildOngoingNotification(title, body, steps, approvalNonce.isNotBlank()))
                if (approvalNonce.isNotBlank() && hasNotificationPermission(this)) {
                    postApprovalNotification(approvalNonce, approvalSummary.ifBlank { body })
                } else {
                    manager?.cancel(APPROVAL_ID)
                }
                PocketRunTileService.requestRefresh(this)
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        startedAtMillis = 0L
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(ONGOING_ID)
        manager?.cancel(APPROVAL_ID)
        actionExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification, withMicrophone: Boolean = false) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (withMicrophone && micGranted) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else {
            0
        }
        ServiceCompat.startForeground(this, ONGOING_ID, notification, type)
    }

    private fun buildLiveScreenNotification(title: String, body: String): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "停止看屏", serviceActionIntent(ACTION_STOP_LIVE_SCREEN, 315))
        if (startedAtMillis > 0L) {
            builder.setWhen(startedAtMillis).setUsesChronometer(true)
        }
        return builder.build()
    }

    private fun openAppIntent(conversationId: String? = null): PendingIntent {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (!conversationId.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_OPEN_CONVERSATION_ID, conversationId)
            }
        }
        val reqCode = if (conversationId.isNullOrBlank()) 301 else 302
        return PendingIntent.getActivity(
            this,
            reqCode,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun serviceActionIntent(action: String, requestCode: Int, nonce: String = ""): PendingIntent {
        val intent = Intent(this, AgentForegroundService::class.java).apply {
            this.action = action
            if (nonce.isNotBlank()) putExtra(EXTRA_APPROVAL_NONCE, nonce)
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildOngoingNotification(
        title: String,
        body: String,
        steps: Int,
        waitingApproval: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "停止任务", serviceActionIntent(ACTION_CANCEL_TURN, 310))

        if (startedAtMillis > 0L) {
            builder.setWhen(startedAtMillis).setUsesChronometer(true)
        }
        if (steps > 0) {
            builder.setSubText("已执行 $steps 步")
        }
        if (waitingApproval) {
            builder.setProgress(0, 0, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }

    private fun postApprovalNotification(nonce: String, summary: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notification = NotificationCompat.Builder(this, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle("PocketRun 需要你的确认")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "允许执行", serviceActionIntent(ACTION_APPROVE_TOOL, 311, nonce))
            .addAction(0, "拒绝", serviceActionIntent(ACTION_REJECT_TOOL, 312, nonce))
            .build()
        manager.notify(APPROVAL_ID, notification)
    }

    private fun postDoneNotification(title: String, body: String, conversationId: String? = null) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notification = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body.ifBlank { "点击查看处理结果" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.ifBlank { "点击查看处理结果" }))
            .setContentIntent(openAppIntent(conversationId))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(DONE_ID, notification)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ONGOING,
                "后台任务进度条",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "保持 AI 任务在后台稳定运行并在任务栏展示实时进度"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_APPROVAL,
                "工具审批提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "敏感操作等待确认时弹出，可在通知栏直接允许或拒绝"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DONE,
                "任务完成提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "AI 任务在后台完成或暂停时提醒"
            },
        )
    }

    companion object {
        private const val CHANNEL_ONGOING = "pocketrun_agent_ongoing"
        private const val CHANNEL_APPROVAL = "pocketrun_agent_approval"
        private const val CHANNEL_DONE = "pocketrun_agent_done"
        private const val ONGOING_ID = 4201
        private const val DONE_ID = 4202
        private const val APPROVAL_ID = 4203
        private const val ACTION_UPDATE = "io.github.kkkhs.pocketrun.action.AGENT_UPDATE"
        private const val ACTION_STOP = "io.github.kkkhs.pocketrun.action.AGENT_STOP"
        private const val ACTION_CANCEL_TURN = "io.github.kkkhs.pocketrun.action.AGENT_CANCEL_TURN"
        private const val ACTION_APPROVE_TOOL = "io.github.kkkhs.pocketrun.action.AGENT_APPROVE_TOOL"
        private const val ACTION_REJECT_TOOL = "io.github.kkkhs.pocketrun.action.AGENT_REJECT_TOOL"
        private const val ACTION_RUN_SCHEDULED_TASK = "io.github.kkkhs.pocketrun.action.RUN_SCHEDULED_TASK"
        private const val ACTION_LIVE_SCREEN = "io.github.kkkhs.pocketrun.action.LIVE_SCREEN"
        private const val ACTION_STOP_LIVE_SCREEN = "io.github.kkkhs.pocketrun.action.STOP_LIVE_SCREEN"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_BODY = "body"
        private const val EXTRA_STEPS = "steps"
        private const val EXTRA_APPROVAL_NONCE = "approval_nonce"
        private const val EXTRA_APPROVAL_SUMMARY = "approval_summary"
        private const val EXTRA_NOTIFY_DONE = "notify_done"
        private const val EXTRA_SCHEDULED_TASK_ID = "scheduled_task_id"
        private const val EXTRA_CONVERSATION_ID = "conversation_id"
        private const val EXTRA_WITH_MIC = "with_mic"

        fun startLiveScreen(
            context: Context,
            title: String,
            body: String,
            withMicrophone: Boolean = false,
        ) {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_LIVE_SCREEN
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_BODY, body)
                    putExtra(EXTRA_WITH_MIC, withMicrophone)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun runScheduledTask(context: Context, taskId: String) {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_RUN_SCHEDULED_TASK
                    putExtra(EXTRA_SCHEDULED_TASK_ID, taskId)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun update(
            context: Context,
            title: String,
            body: String,
            steps: Int = 0,
            approvalNonce: String? = null,
            approvalSummary: String? = null,
        ) {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_BODY, body)
                    putExtra(EXTRA_STEPS, steps)
                    if (!approvalNonce.isNullOrBlank()) {
                        putExtra(EXTRA_APPROVAL_NONCE, approvalNonce)
                        putExtra(EXTRA_APPROVAL_SUMMARY, approvalSummary.orEmpty())
                    }
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(
            context: Context,
            notifyDone: Boolean = false,
            title: String = "",
            body: String = "",
            conversationId: String? = null,
        ) {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_STOP
                    putExtra(EXTRA_NOTIFY_DONE, notifyDone)
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_BODY, body)
                    if (!conversationId.isNullOrBlank()) {
                        putExtra(EXTRA_CONVERSATION_ID, conversationId)
                    }
                }
                context.startService(intent)
            }
        }

        private fun hasNotificationPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                true
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            }
    }
}
