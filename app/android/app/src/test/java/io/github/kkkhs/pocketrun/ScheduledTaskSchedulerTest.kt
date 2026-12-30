package io.github.kkkhs.pocketrun

import android.app.AlarmManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowBroadcastPendingResult

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScheduledTaskSchedulerTest {
    private lateinit var app: Application
    private lateinit var alarmManager: AlarmManager
    private lateinit var shadowAlarmManager: ShadowAlarmManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowAlarmManager = shadowOf(alarmManager)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun syncNextAlarmSchedulesEarliestEnabledTaskWithRtcWakeupAndClampsNearFuture() {
        val now = 1_750_000_000_000L
        val disabledEarliest = sampleTask(
            id = "sched_0000000000000001",
            title = "已禁用",
            enabled = false,
            nextRunAtMillis = now + 10_000L,
        )
        val enabledLater = sampleTask(
            id = "sched_0000000000000002",
            title = "较晚任务",
            enabled = true,
            nextRunAtMillis = now + 180_000L,
        )
        val enabledEarliest = sampleTask(
            id = "sched_0000000000000003",
            title = "最早启用任务",
            enabled = true,
            nextRunAtMillis = now + 60_000L,
        )

        ScheduledTaskScheduler.syncNextAlarm(
            context = app,
            tasks = listOf(disabledEarliest, enabledLater, enabledEarliest),
            nowMillis = now,
        )

        val scheduled = shadowAlarmManager.scheduledAlarms
        assertEquals(1, scheduled.size)
        val alarm = scheduled.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
        assertEquals(now + 60_000L, alarm.getTriggerAtMs())
        assertTrue(alarm.isAllowWhileIdle())

        @Suppress("DEPRECATION")
        val savedIntent = shadowOf(alarm.operation).savedIntent
        assertEquals(ScheduledTaskScheduler.ACTION_TRIGGER_SCHEDULED_TASK, savedIntent.action)
        assertEquals(enabledEarliest.id, savedIntent.getStringExtra(ScheduledTaskScheduler.EXTRA_TASK_ID))

        // Overdue / immediate trigger is safely clamped to now + 5_000ms
        val overdueTask = sampleTask(
            id = "sched_0000000000000004",
            title = "刚过期任务",
            enabled = true,
            nextRunAtMillis = now - 30_000L,
        )
        ScheduledTaskScheduler.syncNextAlarm(context = app, tasks = listOf(overdueTask), nowMillis = now)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
        assertEquals(now + 5_000L, shadowAlarmManager.scheduledAlarms.single().getTriggerAtMs())
    }

    @Test
    fun syncNextAlarmCancelsExistingAlarmWhenNoTasksEnabled() {
        val now = 1_750_000_000_000L
        val activeTask = sampleTask(
            id = "sched_0000000000000010",
            title = "早报",
            enabled = true,
            nextRunAtMillis = now + 90_000L,
        )
        ScheduledTaskScheduler.syncNextAlarm(app, listOf(activeTask), nowMillis = now)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        ScheduledTaskScheduler.syncNextAlarm(
            app,
            listOf(activeTask.copy(enabled = false)),
            nowMillis = now,
        )
        assertTrue("Alarm must be cancelled when no enabled tasks remain", shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun syncNextAlarmFallsBackToAllowWhileIdleWithoutExactAlarmPermission() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val now = 1_750_000_000_000L
        val task = sampleTask(
            id = "sched_0000000000000011",
            title = "权限降级任务",
            enabled = true,
            nextRunAtMillis = now + 120_000L,
        )

        ScheduledTaskScheduler.syncNextAlarm(app, listOf(task), nowMillis = now)

        val scheduled = shadowAlarmManager.scheduledAlarms
        assertEquals(1, scheduled.size)
        val alarm = scheduled.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
        assertEquals(now + 120_000L, alarm.getTriggerAtMs())
        assertTrue("Fallback must still arm an allowWhileIdle alarm", alarm.isAllowWhileIdle())
    }

    @Test
    fun scheduledTaskReceiverStartsForegroundServiceOnlyForMatchingAction() {
        val receiver = ScheduledTaskReceiver()

        receiver.onReceive(app, Intent("io.github.kkkhs.pocketrun.action.UNRELATED"))
        assertNull(shadowOf(app).nextStartedService)

        val triggerIntent = Intent(ScheduledTaskScheduler.ACTION_TRIGGER_SCHEDULED_TASK).apply {
            putExtra(ScheduledTaskScheduler.EXTRA_TASK_ID, "sched_abcdef0123456789")
        }
        receiver.onReceive(app, triggerIntent)

        val started = shadowOf(app).nextStartedService
        assertNotNull("Expected AgentForegroundService to be started", started)
        assertEquals(AgentForegroundService::class.java.name, started.component?.className)
        assertEquals("io.github.kkkhs.pocketrun.action.RUN_SCHEDULED_TASK", started.action)
        assertEquals("sched_abcdef0123456789", started.getStringExtra("scheduled_task_id"))
    }

    @Test
    fun scheduledTaskBootReceiverResyncsOnBootAndTimeChangeAndIgnoresOtherActions() {
        val now = 1_750_000_000_000L
        val stale = sampleTask(
            id = "sched_0000000000000022",
            title = "旧闹钟",
            enabled = true,
            nextRunAtMillis = now + 300_000L,
        )
        ScheduledTaskScheduler.syncNextAlarm(app, listOf(stale), nowMillis = now)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        val receiver = ScheduledTaskBootReceiver()

        // Unrelated broadcast must not touch alarms
        receiver.onReceive(app, Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED))
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        // Boot completed runs async resync and clears stale alarm when store has no enabled tasks
        val bootPending = attachPendingResult(receiver)
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        shadowOf(bootPending).future.get(5, TimeUnit.SECONDS)
        assertTrue("Empty persisted store must clear stale alarm", shadowAlarmManager.scheduledAlarms.isEmpty())

        // Timezone change also triggers resync cleanly
        ScheduledTaskScheduler.syncNextAlarm(app, listOf(stale), nowMillis = now)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
        val tzPending = attachPendingResult(receiver)
        receiver.onReceive(app, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        shadowOf(tzPending).future.get(5, TimeUnit.SECONDS)
        assertTrue(shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    private fun attachPendingResult(receiver: BroadcastReceiver): BroadcastReceiver.PendingResult {
        val creator = ShadowBroadcastPendingResult::class.java.getDeclaredMethod(
            "create",
            Int::class.javaPrimitiveType,
            String::class.java,
            Bundle::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val pendingResult = creator.invoke(null, 0, null, null, false) as BroadcastReceiver.PendingResult
        val setter = BroadcastReceiver::class.java.getMethod(
            "setPendingResult",
            BroadcastReceiver.PendingResult::class.java,
        )
        setter.invoke(receiver, pendingResult)
        return pendingResult
    }

    private fun sampleTask(
        id: String,
        title: String,
        enabled: Boolean,
        nextRunAtMillis: Long,
    ): ScheduledTask = ScheduledTask(
        id = id,
        title = title,
        prompt = "整理今日科技要闻",
        scheduleKind = ScheduleKind.DAILY,
        hour = 8,
        minute = 30,
        intervalHours = 4,
        enabled = enabled,
        createdAtMillis = 1_749_000_000_000L,
        nextRunAtMillis = nextRunAtMillis,
    )
}
