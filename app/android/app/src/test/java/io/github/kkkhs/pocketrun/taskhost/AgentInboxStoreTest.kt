package io.github.kkkhs.pocketrun.taskhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AgentInboxStoreTest {
    @Test
    fun cleansMarkdownIntoReadableSummaryPreview() {
        val md = """
            ### 今日 AI 早报
            - **结论**：能力跳级加速落地
            1. **[OpenAI 发布新模型](https://example.com/1)** — 推理速度翻倍
            2. `Jetpack Compose` 纯原生性能显著提升
        """.trimIndent()
        val preview = AgentInboxCodec.cleanSummaryPreview(md, maxChars = 120)
        assertFalse(preview.contains("https://"))
        assertFalse(preview.contains("###"))
        assertFalse(preview.contains("**"))
        assertFalse(preview.contains("· - "))
        assertTrue(preview.contains("今日 AI 早报"))
        assertTrue(preview.contains("结论：能力跳级加速落地"))
        assertTrue(preview.contains("OpenAI 发布新模型"))
    }

    @Test
    fun encodesAndDecodesInboxItemsRoundTrip() {
        val item = AgentInboxItem(
            id = AgentInboxCodec.newItemId(),
            kind = InboxItemKind.BRIEFING,
            title = "每日 AI 与科技早报",
            summary = "整理了 5 条过去 24 小时 AI 行业核心动态。",
            conversationId = "conv_0123456789abcdef0123456789abcdef",
            taskId = "sched_0123456789abcdef",
            sourceCount = 3,
            createdAtMillis = 1_700_000_000_000L,
            status = InboxItemStatus.UNREAD,
        )
        val decoded = AgentInboxCodec.decode(AgentInboxCodec.encode(listOf(item)))
        assertEquals(1, decoded.size)
        assertEquals(item, decoded[0])
    }

    @Test
    fun formatsRelativeTimeAndSameDayAccurately() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val now = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 3, 20, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals("刚刚", AgentInboxCodec.formatRelativeTime(now - 20_000L, now, tz))
        assertEquals("12 分钟前", AgentInboxCodec.formatRelativeTime(now - 12 * 60_000L, now, tz))
        assertTrue(AgentInboxCodec.isSameLocalDay(now - 3 * 3_600_000L, now, tz))
        assertFalse(AgentInboxCodec.isSameLocalDay(now - 25 * 3_600_000L, now, tz))
    }
}
