package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.app.Activity
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class ArtifactUiState(
    val filePath: String = "",
    val content: String = "",
    val bytes: Int = 0,
    val editMode: Boolean = false,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val loaded: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
)

internal sealed interface ArtifactEffect {
    data object Copied : ArtifactEffect
}

/**
 * ViewModel for reading, previewing, editing, saving, copying, and sharing a single workspace file.
 */
internal class ArtifactViewModel(
    private val workspaceRepository: WorkspaceRepository,
    private val copyToClipboard: (String) -> Boolean,
    private val shareText: (Activity?, String) -> Boolean,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ArtifactUiState())
    val uiState: StateFlow<ArtifactUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ArtifactEffect>(Channel.BUFFERED)
    val effects: Flow<ArtifactEffect> = _effects.receiveAsFlow()

    private var loadJob: Job? = null
    private var saveJob: Job? = null

    fun openFile(filePath: String) {
        val current = _uiState.value
        if (current.filePath == filePath && (current.loaded || (current.loading && loadJob?.isActive == true))) {
            return
        }
        loadJob?.cancel()
        _uiState.value = ArtifactUiState(
            filePath = filePath,
            editMode = !filePath.endsWith(".md"),
            loading = true,
        )
        loadJob = viewModelScope.launch {
            runCatching { workspaceRepository.readFile(filePath) }
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            content = result.content,
                            bytes = result.bytes,
                            loading = false,
                            loaded = true,
                            error = null,
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            loading = false,
                            loaded = false,
                            error = err.message ?: "读取文件失败。",
                        )
                    }
                }
        }
    }

    fun onContentChanged(newContent: String) {
        _uiState.update { it.copy(content = newContent) }
    }

    fun onEditModeChanged(editMode: Boolean) {
        _uiState.update { it.copy(editMode = editMode) }
    }

    fun onCopyCode(snippet: String) {
        copyToClipboard(snippet)
        _effects.trySend(ArtifactEffect.Copied)
    }

    fun onCopyAll() {
        copyToClipboard(_uiState.value.content)
        _uiState.update { it.copy(notice = "已复制到剪贴板") }
        _effects.trySend(ArtifactEffect.Copied)
    }

    fun onShare(activity: Activity? = null) {
        shareText(activity, _uiState.value.content)
    }

    fun onSave() {
        val current = _uiState.value
        if (current.saving || current.filePath.isBlank()) return
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            _uiState.update { it.copy(saving = true, error = null, notice = null) }
            runCatching { workspaceRepository.writeFile(current.filePath, current.content) }
                .onSuccess { written ->
                    _uiState.update {
                        it.copy(
                            bytes = written.bytes,
                            saving = false,
                            notice = "已保存",
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            saving = false,
                            error = err.message ?: "保存失败。",
                        )
                    }
                }
        }
    }

    fun resetSession() {
        loadJob?.cancel()
        saveJob?.cancel()
        loadJob = null
        saveJob = null
        _uiState.value = ArtifactUiState()
    }
}
