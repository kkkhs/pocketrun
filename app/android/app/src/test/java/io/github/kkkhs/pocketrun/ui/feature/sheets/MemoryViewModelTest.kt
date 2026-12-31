package io.github.kkkhs.pocketrun.ui.feature.sheets

import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.memory.MemoryStorage
import io.github.kkkhs.pocketrun.taskhost.MemoryNote
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class InMemoryMemoryStorage : MemoryStorage {
        private val notes = mutableListOf<MemoryNote>()
        private var revision = 0
        private var seq = 0
        var saveError: Throwable? = null

        override fun snapshot(): MemorySnapshot = MemorySnapshot(revision.toString(), notes.toList())

        override fun save(
            expectedRevision: String,
            id: String,
            text: String,
            beforeCommit: () -> Unit,
        ): MemorySnapshot {
            saveError?.let { throw it }
            beforeCommit()
            revision++
            if (id.isEmpty()) {
                notes += MemoryNote("mem_${++seq}", text)
            } else {
                val idx = notes.indexOfFirst { it.id == id }
                if (idx >= 0) notes[idx] = notes[idx].copy(text = text)
            }
            return snapshot()
        }

        override fun delete(expectedRevision: String, id: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            revision++
            notes.removeAll { it.id == id }
            return snapshot()
        }

        override fun clear(expectedRevision: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            revision++
            notes.clear()
            return snapshot()
        }

        override fun close() = Unit
    }

    @Test
    fun addsEditsDeletesClearsAndHandlesSaveErrors() = runTest(mainDispatcherRule.testDispatcher) {
        val storage = InMemoryMemoryStorage()
        val repo = MemoryRepository(storage, ioDispatcher = mainDispatcherRule.testDispatcher)
        val vm = MemoryViewModel(repo)

        // Draft capped at 120 chars; blank ignored
        vm.onDraftNoteChanged("   ")
        vm.onSaveNote()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.snapshot.notes.isEmpty())

        // Add note
        vm.onDraftNoteChanged("回复尽量简短")
        vm.onSaveNote()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.snapshot.notes.size)
        val created = vm.uiState.value.snapshot.notes.single()
        assertEquals("回复尽量简短", created.text)
        assertEquals("", vm.uiState.value.draftNote)

        // Edit note
        vm.startEditNote(created.id, created.text)
        vm.onDraftNoteChanged("回复简短并优先中文表格")
        vm.onSaveNote()
        advanceUntilIdle()
        assertEquals("回复简短并优先中文表格", vm.uiState.value.snapshot.notes.single().text)
        assertNull(vm.uiState.value.editingNoteId)

        // Error surfaces cleanly
        storage.saveError = IllegalStateException("已达 8 条上限")
        vm.onDraftNoteChanged("第二条")
        vm.onSaveNote()
        advanceUntilIdle()
        assertEquals("已达 8 条上限", vm.uiState.value.error)

        // Add second, delete first, clear remaining
        storage.saveError = null
        vm.onSaveNote()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.snapshot.notes.size)

        vm.onDeleteNote(created.id)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.snapshot.notes.size)

        vm.onClearAll()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.snapshot.notes.isEmpty())
        assertNull(vm.uiState.value.error)
    }
}
