package io.github.kkkhs.pocketrun

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSpeechFormatterTest {
    @Test
    fun stripsMarkdownLinksCodeBlocksAndDecorIntoCleanSpokenChinese() {
        val md = """
            ## 今日 AI 早报
            - **结论**：多模态能力加速普及。
            - 来源：[新浪科技](https://example.com/news) 或 https://raw.example.org/a
            ```kotlin
            println("secret")
            ```
            | 项目 | 价格 |
            | --- | --- |
            | 拿铁 | ¥32 |
        """.trimIndent()

        val spoken = VoiceSpeechFormatter.toSpeakableText(md)
        assertFalse(spoken.contains("https://"))
        assertFalse(spoken.contains("**"))
        assertFalse(spoken.contains("##"))
        assertFalse(spoken.contains("println"))
        assertTrue(spoken.contains("今日 AI 早报"))
        assertTrue(spoken.contains("结论"))
        assertTrue(spoken.contains("新浪科技"))
        assertTrue(spoken.contains("代码示例略"))
    }

    @Test
    fun splitsLongTextAtSentenceBoundariesWithinChunkLimit() {
        val longText = (1..20).joinToString("") { "这是第${it}句测试新闻简报，内容非常清晰简洁。" }
        val chunks = VoiceSpeechFormatter.splitChunks(longText, maxChunkChars = 120)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 120 && it.isNotBlank() })
        assertTrue(chunks.first().endsWith("。"))
    }
}
