package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class MemoryUiState(
    val snapshot: MemorySnapshot = MemorySnapshot(revision = "0", notes = emptyList()),
    val draftNote: String = "",
    val editingNoteId: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

private data class MemoryFormState(
    val draftNote: String = "",
    val editingNoteId: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * ViewModel managing user preference memory notes (list, add/edit, delete, and clear).
 */
internal class MemoryViewModel(
    private val memoryRepository: MemoryRepository,
) : ViewModel() {
    private val formState = MutableStateFlow(MemoryFormState())

    val uiState: StateFlow<MemoryUiState> = combine(
        memoryRepository.memory,
        formState,
    ) { snapshot, form ->
        MemoryUiState(
            snapshot = snapshot,
            draftNote = form.draftNote,
            editingNoteId = form.editingNoteId,
            busy = form.busy,
            error = form.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MemoryUiState(snapshot = memoryRepository.memory.value),
    )

    fun onDraftNoteChanged(raw: String) {
        formState.update { it.copy(draftNote = raw.take(MAX_NOTE_INPUT_LENGTH)) }
    }

    fun startEditNote(noteId: String, existingText: String) {
        formState.update {
            it.copy(
                editingNoteId = noteId,
                draftNote = existingText.take(MAX_NOTE_INPUT_LENGTH),
                error = null,
            )
        }
    }

    fun cancelEdit() {
        formState.update { it.copy(editingNoteId = null, draftNote = "", error = null) }
    }

    fun onSaveNote() {
        val current = formState.value
        val trimmed = current.draftNote.trim()
        if (current.busy || trimmed.isEmpty()) return
        val targetId = current.editingNoteId.orEmpty()
        viewModelScope.launch {
            formState.update { it.copy(busy = true, error = null) }
            runCatching { memoryRepository.saveNote(targetId, trimmed) }
                .onSuccess {
                    formState.update { it.copy(draftNote = "", editingNoteId = null, busy = false, error = null) }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    formState.update {
                        it.copy(
                            busy = false,
                            error = err.message ?: "保存记忆失败（请检查条数或长度上限）。",
                        )
                    }
                }
        }
    }

    fun onDeleteNote(noteId: String) {
        if (formState.value.busy) return
        viewModelScope.launch {
            formState.update { it.copy(busy = true) }
            runCatching { memoryRepository.deleteNote(noteId) }
                .onSuccess {
                    formState.update { state ->
                        if (state.editingNoteId == noteId) {
                            state.copy(editingNoteId = null, draftNote = "", busy = false, error = null)
                        } else {
                            state.copy(busy = false)
                        }
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    formState.update { it.copy(busy = false, error = err.message) }
                }
        }
    }

    fun onClearAll() {
        if (formState.value.busy) return
        viewModelScope.launch {
            formState.update { it.copy(busy = true, error = null) }
            runCatching { memoryRepository.clear() }
                .onSuccess {
                    formState.update { it.copy(draftNote = "", editingNoteId = null, busy = false, error = null) }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    formState.update { it.copy(busy = false, error = err.message ?: "清空记忆失败。") }
                }
        }
    }

    fun resetTransientState() {
        formState.update { it.copy(draftNote = "", editingNoteId = null, error = null) }
    }

    companion object {
        private const val MAX_NOTE_INPUT_LENGTH = 120
    }
}
