package io.github.kkkhs.pocketrun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileNameSanitizerTest {
    @Test
    fun preservesChineseFileNamesAndDefaultMarkdownExtension() {
        assertEquals("购物清单.md", PocketRunController.sanitizeWorkspaceFileName("购物清单"))
        assertEquals("读书笔记.txt", PocketRunController.sanitizeWorkspaceFileName("读书笔记.txt"))
        assertEquals("2026_旅行计划.md", PocketRunController.sanitizeWorkspaceFileName("2026 旅行计划.md"))
    }

    @Test
    fun neutralizesPathTraversalAndClampsUtf8Bytes() {
        assertEquals("passwd.md", PocketRunController.sanitizeWorkspaceFileName("../../etc/passwd"))
        val tooLong = "超长中文笔记名称".repeat(12) + ".md"
        val sanitized = PocketRunController.sanitizeWorkspaceFileName(tooLong)
        assertTrue(sanitized.endsWith(".md"))
        assertTrue(sanitized.toByteArray(Charsets.UTF_8).size <= 80)
        assertFalse(sanitized.contains(".."))
    }

    @Test
    fun fallsBackToTimestampWhenBlankOrPunctuationOnly() {
        val fallback = PocketRunController.sanitizeWorkspaceFileName("   ///...  ", fallbackPrefix = "note")
        assertTrue(fallback.startsWith("note_"))
        assertTrue(fallback.endsWith(".md"))
    }
}
