package io.github.kkkhs.pocketrun.ui.feature.files

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceFileNameSanitizer
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.ui.components.formatByteSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow workspace file operations port enabling pure-JVM testing of [WorkspaceFilesViewModel]. */
internal interface WorkspaceFilesPort {
    val workspaceFiles: StateFlow<List<WorkspaceFileItem>>
    suspend fun refresh(): List<WorkspaceFileItem>
    suspend fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi
    suspend fun deleteFile(relativePath: String)
    suspend fun importTextDocument(uriString: String): WorkspaceFileContentUi
}

internal class RepositoryWorkspaceFilesPort(
    private val repository: WorkspaceRepository,
) : WorkspaceFilesPort {
    override val workspaceFiles: StateFlow<List<WorkspaceFileItem>> get() = repository.workspaceFiles
    override suspend fun refresh(): List<WorkspaceFileItem> = repository.refresh()
    override suspend fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi =
        repository.writeFile(relativePath, content)

    override suspend fun deleteFile(relativePath: String) {
        repository.deleteFile(relativePath)
    }
    override suspend fun importTextDocument(uriString: String): WorkspaceFileContentUi =
        repository.importTextDocument(Uri.parse(uriString))
}

@Immutable
internal data class WorkspaceFilesUiState(
    val files: List<WorkspaceFileItem> = emptyList(),
    val error: String? = null,
    val showNewNoteDialog: Boolean = false,
    val newFileName: String = "",
    val newFileBody: String = "",
    val pendingDeletePath: String? = null,
)

internal sealed interface WorkspaceFilesAction {
    data object Refresh : WorkspaceFilesAction
    data object OpenNewNoteDialog : WorkspaceFilesAction
    data object DismissNewNoteDialog : WorkspaceFilesAction
    data class UpdateNewFileName(val value: String) : WorkspaceFilesAction
    data class UpdateNewFileBody(val value: String) : WorkspaceFilesAction
    data object SaveNewNote : WorkspaceFilesAction
    data object RequestImportDocument : WorkspaceFilesAction
    data class ImportDocumentUri(val uriString: String) : WorkspaceFilesAction
    data class ReportError(val message: String) : WorkspaceFilesAction
    data class RequestDeleteFile(val path: String) : WorkspaceFilesAction
    data object CancelDeleteFile : WorkspaceFilesAction
    data object ConfirmDeleteFile : WorkspaceFilesAction
}

internal sealed interface WorkspaceFilesEffect {
    data class ShowNotice(val message: String) : WorkspaceFilesEffect
    data object LaunchDocumentImporter : WorkspaceFilesEffect
}

private data class WorkspaceFilesLocalState(
    val error: String? = null,
    val showNewNoteDialog: Boolean = false,
    val newFileName: String = "",
    val newFileBody: String = "",
    val pendingDeletePath: String? = null,
)

/**
 * UDF ViewModel owning workspace file listing, note creation with sanitized names,
 * text document import, and two-step delete confirmation.
 */
internal class WorkspaceFilesViewModel(
    private val filesPort: WorkspaceFilesPort,
) : ViewModel() {
    private val localState = MutableStateFlow(WorkspaceFilesLocalState())

    private val _effects = Channel<WorkspaceFilesEffect>(Channel.BUFFERED)
    val effects: Flow<WorkspaceFilesEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<WorkspaceFilesUiState> = combine(
        filesPort.workspaceFiles,
        localState,
    ) { files, local ->
        WorkspaceFilesUiState(
            files = files,
            error = local.error,
            showNewNoteDialog = local.showNewNoteDialog,
            newFileName = local.newFileName,
            newFileBody = local.newFileBody,
            pendingDeletePath = local.pendingDeletePath,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = WorkspaceFilesUiState(files = filesPort.workspaceFiles.value),
    )

    fun onAction(action: WorkspaceFilesAction) {
        when (action) {
            WorkspaceFilesAction.Refresh -> refreshFiles()
            WorkspaceFilesAction.OpenNewNoteDialog -> localState.update {
                it.copy(showNewNoteDialog = true, newFileName = "", newFileBody = "")
            }
            WorkspaceFilesAction.DismissNewNoteDialog -> localState.update {
                it.copy(showNewNoteDialog = false)
            }
            is WorkspaceFilesAction.UpdateNewFileName -> localState.update {
                it.copy(newFileName = action.value.take(48))
            }
            is WorkspaceFilesAction.UpdateNewFileBody -> localState.update {
                it.copy(newFileBody = action.value)
            }
            WorkspaceFilesAction.SaveNewNote -> saveNewNote()
            WorkspaceFilesAction.RequestImportDocument -> {
                _effects.trySend(WorkspaceFilesEffect.LaunchDocumentImporter)
            }
            is WorkspaceFilesAction.ImportDocumentUri -> importDocument(action.uriString)
            is WorkspaceFilesAction.ReportError -> localState.update { it.copy(error = action.message) }
            is WorkspaceFilesAction.RequestDeleteFile -> localState.update {
                it.copy(pendingDeletePath = action.path)
            }
            WorkspaceFilesAction.CancelDeleteFile -> localState.update {
                it.copy(pendingDeletePath = null)
            }
            WorkspaceFilesAction.ConfirmDeleteFile -> confirmDeleteFile()
        }
    }

    private fun refreshFiles() {
        viewModelScope.launch {
            runCatching { filesPort.refresh() }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun saveNewNote() {
        val current = localState.value
        val fileName = WorkspaceFileNameSanitizer.sanitize(current.newFileName, fallbackPrefix = "note")
        val body = current.newFileBody.ifBlank { "# $fileName\n" }
        localState.update { it.copy(showNewNoteDialog = false, error = null) }
        viewModelScope.launch {
            runCatching { filesPort.writeFile(fileName, body) }
                .onSuccess { written ->
                    _effects.trySend(WorkspaceFilesEffect.ShowNotice("已新建 ${written.path}"))
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(error = err.message ?: "新建笔记失败。") }
                }
        }
    }

    private fun importDocument(uriString: String) {
        localState.update { it.copy(error = null) }
        viewModelScope.launch {
            runCatching { filesPort.importTextDocument(uriString) }
                .onSuccess { imported ->
                    _effects.trySend(
                        WorkspaceFilesEffect.ShowNotice(
                            "已导入 ${imported.path}（${formatByteSize(imported.bytes.toLong())}）",
                        ),
                    )
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(error = err.message ?: "导入文件失败。") }
                }
        }
    }

    private fun confirmDeleteFile() {
        val target = localState.value.pendingDeletePath ?: return
        localState.update { it.copy(pendingDeletePath = null) }
        viewModelScope.launch {
            runCatching { filesPort.deleteFile(target) }
                .onSuccess { _effects.trySend(WorkspaceFilesEffect.ShowNotice("已删除 $target")) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(error = err.message) }
                }
        }
    }
}
