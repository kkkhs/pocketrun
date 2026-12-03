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

/**
 * Lightweight foreground keep-alive service while an AI turn is executing.
 * Prevents OEM background freezing during multi-step app automation or long streaming
 * and posts a concise completion alert when the task finishes.
 */
class AgentForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val notifyDone = intent.getBooleanExtra(EXTRA_NOTIFY_DONE, false)
                val doneTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val doneBody = intent.getStringExtra(EXTRA_BODY).orEmpty()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(ONGOING_ID)
                if (notifyDone && doneTitle.isNotBlank() && hasNotificationPermission(this)) {
                    postDoneNotification(doneTitle, doneBody)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "PocketRun 正在运行" }
                val body = intent?.getStringExtra(EXTRA_BODY).orEmpty().ifBlank { "正在为你处理当前任务…" }
                startForegroundCompat(buildOngoingNotification(title, body))
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(ONGOING_ID)
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, ONGOING_ID, notification, type)
    }

    private fun openAppIntent(): PendingIntent {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            this,
            301,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildOngoingNotification(title: String, body: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun postDoneNotification(title: String, body: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notification = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body.ifBlank { "点击查看处理结果" })
            .setContentIntent(openAppIntent())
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
                "后台任务运行中",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "保持 AI 任务在后台稳定运行并展示进度"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DONE,
                "任务完成提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "AI 任务在后台完成或需要确认时提醒"
            },
        )
    }

    companion object {
        private const val CHANNEL_ONGOING = "pocketrun_agent_ongoing"
        private const val CHANNEL_DONE = "pocketrun_agent_done"
        private const val ONGOING_ID = 4201
        private const val DONE_ID = 4202
        private const val ACTION_UPDATE = "io.github.kkkhs.pocketrun.action.AGENT_UPDATE"
        private const val ACTION_STOP = "io.github.kkkhs.pocketrun.action.AGENT_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_BODY = "body"
        private const val EXTRA_NOTIFY_DONE = "notify_done"

        fun update(context: Context, title: String, body: String) {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_BODY, body)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context, notifyDone: Boolean = false, title: String = "", body: String = "") {
            runCatching {
                val intent = Intent(context, AgentForegroundService::class.java).apply {
                    action = ACTION_STOP
                    putExtra(EXTRA_NOTIFY_DONE, notifyDone)
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_BODY, body)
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
