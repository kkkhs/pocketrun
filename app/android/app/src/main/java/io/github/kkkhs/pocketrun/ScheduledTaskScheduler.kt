package io.github.kkkhs.pocketrun

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskStore
import kotlin.concurrent.thread

/**
 * Arms a single rolling Android AlarmManager trigger for the earliest enabled ScheduledTask.
 * Uses setExactAndAllowWhileIdle when permitted, falling back safely to setAndAllowWhileIdle
 * so Android 12–15 devices never throw SecurityException without special alarm grants.
 */
internal object ScheduledTaskScheduler {
    private const val TAG = "PocketRunSchedule"
    private const val ALARM_REQUEST_CODE = 5401
    const val ACTION_TRIGGER_SCHEDULED_TASK = "io.github.kkkhs.pocketrun.action.TRIGGER_SCHEDULED_TASK"
    const val EXTRA_TASK_ID = "scheduled_task_id"

    fun syncNextAlarm(context: Context, tasks: List<ScheduledTask>, nowMillis: Long = System.currentTimeMillis()) {
        val appCtx = context.applicationContext
        val manager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val next = tasks
            .filter { it.enabled && it.nextRunAtMillis > 0L }
            .minByOrNull { it.nextRunAtMillis }

        if (next == null) {
            val existing = buildPendingIntent(appCtx, taskId = null, flags = PendingIntent.FLAG_NO_CREATE)
            if (existing != null) {
                manager.cancel(existing)
                existing.cancel()
            }
            return
        }

        val triggerAt = maxOf(next.nextRunAtMillis, nowMillis + 5_000L)
        val pending = buildPendingIntent(appCtx, taskId = next.id, flags = PendingIntent.FLAG_UPDATE_CURRENT)
            ?: return

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { manager.canScheduleExactAlarms() }.getOrDefault(false)

        try {
            if (canExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                manager.set(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
            Log.i(TAG, "Armed next scheduled task ${next.id} (${next.title}) for $triggerAt (exact=$canExact)")
        } catch (error: SecurityException) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                } else {
                    manager.set(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Failed to arm alarm for ${next.id}: ${error.message}")
        }
    }

    private fun buildPendingIntent(context: Context, taskId: String?, flags: Int): PendingIntent? {
        val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULED_TASK
            if (!taskId.isNullOrBlank()) putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ScheduledTaskScheduler.ACTION_TRIGGER_SCHEDULED_TASK) return
        val taskId = intent.getStringExtra(ScheduledTaskScheduler.EXTRA_TASK_ID).orEmpty()
        AgentForegroundService.runScheduledTask(context.applicationContext, taskId)
    }
}

class ScheduledTaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
            )
        ) {
            return
        }
        val pending = goAsync()
        val appCtx = context.applicationContext
        thread(name = "PocketRun-BootResync") {
            try {
                val store = ScheduledTaskStore(appCtx)
                try {
                    ScheduledTaskScheduler.syncNextAlarm(appCtx, store.list())
                } finally {
                    store.close()
                }
            } catch (_: Exception) {
                // Ignore corrupt/locked direct-boot reads until user unlocks.
            } finally {
                pending.finish()
            }
        }
    }
}
