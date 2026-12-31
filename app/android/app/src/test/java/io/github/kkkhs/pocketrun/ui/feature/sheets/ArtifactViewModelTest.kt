package io.github.kkkhs.pocketrun.ui.feature.sheets

import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceStorage
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArtifactViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class InMemoryWorkspaceStorage : WorkspaceStorage {
        val files = linkedMapOf<String, String>()
        var failOnWrite = false

        override fun listFileSummaries(): List<Pair<String, Long>> =
            files.map { (k, v) -> k to v.toByteArray(Charsets.UTF_8).size.toLong() }

        override fun readFile(relativePath: String): WorkspaceFileContentUi {
            val content = files[relativePath] ?: throw IllegalStateException("文件不存在：$relativePath")
            return WorkspaceFileContentUi(relativePath, content, content.toByteArray(Charsets.UTF_8).size, "sha")
        }

        override fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi {
            if (failOnWrite) throw IllegalStateException("写入失败")
            files[relativePath] = content
            return readFile(relativePath)
        }

        override fun deleteFile(relativePath: String): Boolean = files.remove(relativePath) != null
    }

    @Test
    fun loadsMarkdownInReadModeEditsSavesCopiesAndShares() = runTest(mainDispatcherRule.testDispatcher) {
        val storage = InMemoryWorkspaceStorage().apply {
            files["report.md"] = "# 标题\n正文"
            files["notes.txt"] = "plain text"
        }
        val repo = WorkspaceRepository(storage, ioDispatcher = mainDispatcherRule.testDispatcher)
        val copied = mutableListOf<String>()
        val shared = mutableListOf<String>()
        val vm = ArtifactViewModel(
            workspaceRepository = repo,
            copyToClipboard = {
                copied += it
                true
            },
            shareText = { _, text ->
                shared += text
                true
            },
        )

        // Markdown defaults to read mode
        vm.openFile("report.md")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.loading)
        assertFalse(vm.uiState.value.editMode)
        assertEquals("# 标题\n正文", vm.uiState.value.content)

        // Re-opening same path while loaded preserves unsaved edits (e.g. configuration change)
        vm.onEditModeChanged(true)
        vm.onContentChanged("# 标题\n修改后")
        vm.openFile("report.md")
        advanceUntilIdle()
        assertEquals("# 标题\n修改后", vm.uiState.value.content)

        // Save updates repository and notice
        vm.onSave()
        advanceUntilIdle()
        assertEquals("已保存", vm.uiState.value.notice)
        assertEquals("# 标题\n修改后", storage.files["report.md"])

        // Copy & Share emit effect / delegate
        var copiedEffectCount = 0
        val effectJob = launch {
            vm.effects.first()
            copiedEffectCount++
        }
        vm.onCopyAll()
        vm.onShare()
        advanceUntilIdle()
        assertEquals(listOf("# 标题\n修改后"), copied)
        assertEquals(listOf("# 标题\n修改后"), shared)
        assertEquals(1, copiedEffectCount)
        assertEquals("已复制到剪贴板", vm.uiState.value.notice)

        // Reset + non-markdown defaults to edit mode
        vm.resetSession()
        vm.openFile("notes.txt")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.editMode)
        assertEquals("plain text", vm.uiState.value.content)

        // Write error populates error without crashing
        storage.failOnWrite = true
        vm.onSave()
        advanceUntilIdle()
        assertEquals("写入失败", vm.uiState.value.error)
        assertNull(vm.uiState.value.notice)
        effectJob.cancel()
    }
}
