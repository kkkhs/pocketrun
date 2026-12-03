package io.github.kkkhs.pocketrun

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import moe.shizuku.manager.adb.AdbInvalidPairingCodeException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbPairingClient
import moe.shizuku.manager.adb.AdbTransport
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Foreground notification service that discovers local wireless ADB pairing via mDNS
 * and accepts the 6-digit pairing code through RemoteInput so the user never leaves
 * Android's "Pair device with pairing code" dialog.
 */
class AdbPairingService : Service() {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-AdbPairSvc") }
    private var unsubscribe: (() -> Unit)? = null
    @Volatile private var pairingInFlight = false

    private val key by lazy(LazyThreadSafetyMode.NONE) {
        AdbKey(
            PreferenceAdbKeyStore(applicationContext.getSharedPreferences("pocketrun_adb_identity", 0)),
            "pocketrun@android",
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_REPLY -> {
                val input = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_PAIRING_CODE)?.toString()?.trim().orEmpty()
                handlePairingReply(input)
                return START_NOT_STICKY
            }
            else -> {
                startSearching()
                return START_NOT_STICKY
            }
        }
    }

    private fun startSearching() {
        AdbDiscoveryCoordinator.setPairingServiceActive(true)
        AdbDiscoveryCoordinator.startDiscovery(this, SERVICE_OWNER)
        if (unsubscribe == null) {
            unsubscribe = AdbDiscoveryCoordinator.addListener { snapshot ->
                if (snapshot.pairingServiceActive && !pairingInFlight) {
                    notifyForeground(buildWorkingNotification(snapshot))
                }
            }
        }
        val initial = AdbDiscoveryCoordinator.snapshot()
        startForegroundCompat(buildWorkingNotification(initial))
    }

    private fun handlePairingReply(rawCode: String) {
        val code = rawCode.filter(Char::isDigit)
        if (!Regex("[0-9]{6}").matches(code)) {
            AdbDiscoveryCoordinator.updatePairingResult("error", "请输入系统弹窗中的 6 位数字配对码。")
            notifyForeground(buildWorkingNotification(AdbDiscoveryCoordinator.snapshot()))
            return
        }
        val snap = AdbDiscoveryCoordinator.snapshot()
        val port = snap.pairingPort
        if (port !in 1..65535) {
            AdbDiscoveryCoordinator.updatePairingResult(
                "error",
                "暂未发现配对端口，请确认「使用配对码配对设备」弹窗仍处于打开状态。",
            )
            notifyForeground(buildWorkingNotification(AdbDiscoveryCoordinator.snapshot()))
            return
        }
        if (pairingInFlight) return
        pairingInFlight = true
        AdbDiscoveryCoordinator.updatePairingResult("pairing", "正在配对本机无线调试（端口 $port）…")
        notifyForeground(buildWorkingNotification(AdbDiscoveryCoordinator.snapshot()))

        val candidates = LocalNetworkAddresses.preferredCandidateHosts(snap.pairingHost)
        worker.execute {
            var lastError: Exception? = null
            var paired = false
            for (host in candidates) {
                val transport = AdbTransport(12_000)
                try {
                    transport.beginDeadline()
                    AdbPairingClient(host, port, code, key, transport).use { client ->
                        if (client.start()) {
                            paired = true
                        } else {
                            throw AdbInvalidPairingCodeException()
                        }
                    }
                    break
                } catch (invalid: AdbInvalidPairingCodeException) {
                    lastError = invalid
                    break
                } catch (io: IOException) {
                    lastError = io
                } catch (other: Exception) {
                    lastError = other
                    break
                } finally {
                    transport.close()
                }
            }
            pairingInFlight = false
            if (paired) {
                AdbDiscoveryCoordinator.updatePairingResult(
                    "paired",
                    "无线调试配对成功！点此返回 PocketRun 即可一键启动虚拟屏。",
                )
                postCompletionNotification()
                stopServiceCleanly()
            } else {
                val message = when (lastError) {
                    is AdbInvalidPairingCodeException -> "配对码不正确，请核对弹窗中的 6 位数字后重试。"
                    else -> "配对失败：${lastError?.message ?: "请保持配对弹窗打开并重试。"}"
                }
                AdbDiscoveryCoordinator.updatePairingResult("error", message)
                notifyForeground(buildWorkingNotification(AdbDiscoveryCoordinator.snapshot()))
            }
        }
    }

    private fun stopServiceCleanly() {
        unsubscribe?.invoke()
        unsubscribe = null
        AdbDiscoveryCoordinator.setPairingServiceActive(false)
        AdbDiscoveryCoordinator.stopDiscovery(SERVICE_OWNER)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        unsubscribe?.invoke()
        unsubscribe = null
        AdbDiscoveryCoordinator.setPairingServiceActive(false)
        AdbDiscoveryCoordinator.stopDiscovery(SERVICE_OWNER)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun notifyForeground(notification: Notification) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun postCompletionNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val done = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle("PocketRun 无线调试配对成功")
            .setContentText("点此返回 PocketRun，一键连接并启动后台虚拟屏")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()
        manager.notify(RESULT_NOTIFICATION_ID, done)
    }

    private fun buildWorkingNotification(snapshot: AdbDiscoveryCoordinator.Snapshot): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, AdbPairingService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hasPort = snapshot.pairingPort in 1..65535
        val title = when {
            snapshot.pairingState == "pairing" -> "正在配对无线调试…"
            snapshot.pairingState == "error" -> "配对未成功，可直接重试"
            hasPort -> "已发现配对端口 ${snapshot.pairingPort}"
            else -> "等待无线调试配对服务"
        }
        val body = when {
            snapshot.pairingState == "pairing" -> snapshot.pairingMessage
            snapshot.pairingState == "error" -> snapshot.pairingMessage
            hasPort -> "无需离开当前页面，直接点下方输入 6 位配对码即可"
            else -> "请在系统「无线调试」中点击「使用配对码配对设备」，不要切回 App"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pocketrun)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(!hasPort)
            .setContentIntent(contentIntent)

        if (hasPort && snapshot.pairingState != "pairing") {
            val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
                .setLabel("输入 6 位数字配对码")
                .build()
            val replyIntent = Intent(this, AdbPairingService::class.java).setAction(ACTION_REPLY)
            val replyFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val replyPending = PendingIntent.getService(this, REQ_REPLY, replyIntent, replyFlags)
            val replyAction = NotificationCompat.Action.Builder(
                R.drawable.ic_stat_pocketrun,
                "输入 6 位配对码",
                replyPending,
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(false)
                .build()
            builder.addAction(replyAction)
        }
        builder.addAction(0, "停止搜索", stopPending)
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "无线调试自动配对",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "自动发现本机无线调试配对端口，支持在通知栏直接输入 6 位配对码"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "io.github.kkkhs.pocketrun.action.START_ADB_PAIRING"
        const val ACTION_STOP = "io.github.kkkhs.pocketrun.action.STOP_ADB_PAIRING"
        const val ACTION_REPLY = "io.github.kkkhs.pocketrun.action.REPLY_ADB_PAIRING"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val CHANNEL_ID = "pocketrun_adb_pairing"
        private const val SERVICE_OWNER = "pairing_service"
        private const val NOTIFICATION_ID = 2001
        private const val RESULT_NOTIFICATION_ID = 2002
        private const val REQ_OPEN_APP = 100
        private const val REQ_REPLY = 101
        private const val REQ_STOP = 102

        fun startIntent(context: Context): Intent =
            Intent(context, AdbPairingService::class.java).setAction(ACTION_START)

        fun stopIntent(context: Context): Intent =
            Intent(context, AdbPairingService::class.java).setAction(ACTION_STOP)
    }
}
