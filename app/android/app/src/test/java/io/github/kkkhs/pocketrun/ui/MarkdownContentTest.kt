package io.github.kkkhs.pocketrun.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownContentTest {
    @Test fun parsesHeadingsCodeListsAndGfmTables() {
        val sample = """
            # 标题一
            普通段落，包含 **加粗** 和 `inline()`。

            - 第一项
            - 第二项

            | 项目 | 数值 |
            | --- | --- |
            | 包体 | 14 MB |

            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(sample)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.level == 1 && it.text == "标题一" })
        assertTrue(blocks.any { it is MarkdownBlock.Bullet && it.text == "第一项" })
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(listOf("项目", "数值"), table.headers)
        assertEquals(listOf(listOf("包体", "14 MB")), table.rows)
        val code = blocks.filterIsInstance<MarkdownBlock.Code>().single()
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.content)
    }
}
