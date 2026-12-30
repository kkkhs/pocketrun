package io.github.kkkhs.pocketrun.ui.feature.files

import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
class WorkspaceFilesViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeWorkspaceFilesPort : WorkspaceFilesPort {
        override val workspaceFiles = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
        var refreshCalls = 0
        val written = mutableListOf<Pair<String, String>>()
        val deleted = mutableListOf<String>()
        var importResult: Result<WorkspaceFileContentUi> = Result.success(
            WorkspaceFileContentUi("imported.txt", "hello", 5, "sha"),
        )
        var writeFailure: Throwable? = null

        override suspend fun refresh(): List<WorkspaceFileItem> {
            refreshCalls++
            return workspaceFiles.value
        }

        override suspend fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi {
            writeFailure?.let { throw it }
            written += relativePath to content
            val item = WorkspaceFileItem(relativePath, content.toByteArray().size.toLong())
            workspaceFiles.value = workspaceFiles.value + item
            return WorkspaceFileContentUi(relativePath, content, item.bytes.toInt(), "sha")
        }

        override suspend fun deleteFile(relativePath: String) {
            deleted += relativePath
            workspaceFiles.value = workspaceFiles.value.filterNot { it.path == relativePath }
        }

        override suspend fun importTextDocument(uriString: String): WorkspaceFileContentUi =
            importResult.getOrThrow()
    }

    @Test
    fun createsSanitizedNoteImportsDocumentAndDeletesWithConfirmation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val port = FakeWorkspaceFilesPort()
            val vm = WorkspaceFilesViewModel(port)
            val effects = mutableListOf<WorkspaceFilesEffect>()
            val collector = launch { vm.effects.collect { effects += it } }

            // Refresh
            vm.onAction(WorkspaceFilesAction.Refresh)
            advanceUntilIdle()
            assertEquals(1, port.refreshCalls)

            // Create new note with traversal sanitization & default body fallback
            vm.onAction(WorkspaceFilesAction.OpenNewNoteDialog)
            vm.onAction(WorkspaceFilesAction.UpdateNewFileName("../../购物清单"))
            vm.onAction(WorkspaceFilesAction.UpdateNewFileBody(""))
            vm.onAction(WorkspaceFilesAction.SaveNewNote)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.showNewNoteDialog)
            assertEquals("购物清单.md", port.written.single().first)
            assertEquals("# 购物清单.md\n", port.written.single().second)
            assertTrue(effects.contains(WorkspaceFilesEffect.ShowNotice("已新建 购物清单.md")))

            // Import document launches picker and handles both success & failure
            vm.onAction(WorkspaceFilesAction.RequestImportDocument)
            advanceUntilIdle()
            assertTrue(effects.contains(WorkspaceFilesEffect.LaunchDocumentImporter))

            vm.onAction(WorkspaceFilesAction.ImportDocumentUri("content://docs/1"))
            advanceUntilIdle()
            assertTrue(effects.any { it is WorkspaceFilesEffect.ShowNotice && it.message.contains("已导入 imported.txt") })

            port.importResult = Result.failure(IllegalStateException("不支持二进制文件"))
            vm.onAction(WorkspaceFilesAction.ImportDocumentUri("content://docs/2"))
            advanceUntilIdle()
            assertEquals("不支持二进制文件", vm.uiState.value.error)

            // Delete confirmation flow
            vm.onAction(WorkspaceFilesAction.RequestDeleteFile("购物清单.md"))
            advanceUntilIdle()
            assertEquals("购物清单.md", vm.uiState.value.pendingDeletePath)

            vm.onAction(WorkspaceFilesAction.CancelDeleteFile)
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeletePath)
            assertTrue(port.deleted.isEmpty())

            vm.onAction(WorkspaceFilesAction.RequestDeleteFile("购物清单.md"))
            vm.onAction(WorkspaceFilesAction.ConfirmDeleteFile)
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeletePath)
            assertEquals(listOf("购物清单.md"), port.deleted)
            assertTrue(effects.contains(WorkspaceFilesEffect.ShowNotice("已删除 购物清单.md")))

            collector.cancel()
        }
}
