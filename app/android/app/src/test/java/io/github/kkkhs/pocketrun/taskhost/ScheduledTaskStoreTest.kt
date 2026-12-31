package io.github.kkkhs.pocketrun.taskhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduledTaskStoreTest {
    @Test
    fun computesNextRunForDailyOnceAndIntervalSchedules() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val morning = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 3, 7, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // 08:30 today is still ahead -> should fire today at 08:30
        val sameDay = ScheduledTaskClock.computeNextRunMillis(ScheduleKind.DAILY, 8, 30, 4, morning, tz)
        val sameDayCal = Calendar.getInstance(tz).apply { timeInMillis = sameDay }
        assertEquals(3, sameDayCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, sameDayCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, sameDayCal.get(Calendar.MINUTE))

        // 07:00 today already passed -> should roll over to tomorrow 07:00
        val nextDay = ScheduledTaskClock.computeNextRunMillis(ScheduleKind.DAILY, 7, 0, 4, morning, tz)
        val nextDayCal = Calendar.getInstance(tz).apply { timeInMillis = nextDay }
        assertEquals(4, nextDayCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, nextDayCal.get(Calendar.HOUR_OF_DAY))

        // Interval 4 hours -> exact +4h
        val interval = ScheduledTaskClock.computeNextRunMillis(ScheduleKind.INTERVAL_HOURS, 0, 0, 4, morning, tz)
        assertEquals(morning + 4 * 3_600_000L, interval)
    }

    @Test
    fun encodesAndDecodesScheduledTasksRoundTrip() {
        val task = ScheduledTask(
            id = ScheduledTaskCodec.newTaskId(),
            title = "每日 AI 早报",
            prompt = "联网搜索近 24 小时 AI 行业动态并输出 5 条要点",
            scheduleKind = ScheduleKind.DAILY,
            hour = 8,
            minute = 30,
            intervalHours = 4,
            enabled = true,
            createdAtMillis = 1_700_000_000_000L,
            nextRunAtMillis = 1_700_003_600_000L,
            lastRunAtMillis = 1_699_990_000_000L,
            lastStatus = "succeeded",
            lastSummary = "已整理 5 条今日 AI 要闻。",
            lastConversationId = "conv_0123456789abcdef0123456789abcdef",
        )
        val encoded = ScheduledTaskCodec.encode(listOf(task))
        val decoded = ScheduledTaskCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(task, decoded[0])
        assertEquals("每天 08:30", ScheduledTaskClock.formatScheduleLabel(decoded[0]))
    }

    @Test
    fun validatesScheduleToolsAndRequiresApprovalForMutations() {
        val listAction = ToolSchema.validate(RawToolCall("schedule.list", emptyMap()))
        assertEquals(ParsedAction.ScheduleList, listAction)
        assertFalse(listAction.approvalRequired)

        val createAction = ToolSchema.validate(
            RawToolCall(
                "schedule.create",
                mapOf(
                    "title" to "早报推送",
                    "prompt" to "搜集今日科技新闻",
                    "schedule_type" to "daily",
                    "hour" to 8,
                    "minute" to 15,
                ),
            ),
        )
        assertTrue(createAction is ParsedAction.ScheduleCreate)
        assertTrue(createAction.approvalRequired)

        val id = ScheduledTaskCodec.newTaskId()
        val deleteAction = ToolSchema.validate(RawToolCall("schedule.delete", mapOf("task_id" to id)))
        assertEquals(ParsedAction.ScheduleDelete(id), deleteAction)
        assertTrue(deleteAction.approvalRequired)
    }

    @Test
    fun mapsHttpAndNetworkFailuresToActionableChineseHints() {
        assertTrue(ChatEngine.friendlyTransportError(IllegalStateException("OPENAI_HTTP_401")).contains("401"))
        assertTrue(ChatEngine.friendlyTransportError(IllegalStateException("OPENAI_HTTP_404")).contains("404"))
        assertTrue(ChatEngine.friendlyTransportError(IllegalStateException("OPENAI_HTTP_429")).contains("429"))
        assertTrue(ChatEngine.friendlyTransportError(IllegalStateException("OPENAI_HTTP_503")).contains("503"))
        assertTrue(ChatEngine.friendlyTransportError(java.net.UnknownHostException("api.example.com")).contains("域名"))
    }
}
