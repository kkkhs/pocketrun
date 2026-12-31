package io.github.kkkhs.pocketrun.ui.feature.onboarding

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.ui.feature.settings.BUILTIN_MODEL_PRESETS
import io.github.kkkhs.pocketrun.ui.feature.settings.ModelPresetItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow model connection/save contract enabling pure-JVM testing of [OnboardingViewModel]. */
internal interface OnboardingModelPort {
    suspend fun testConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long

    suspend fun saveProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    )
}

internal class RepositoryOnboardingModelPort(
    private val repository: ModelConfigRepository,
) : OnboardingModelPort {
    override suspend fun testConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long = repository.testConnection(endpoint, model, apiKey, protocol)

    override suspend fun saveProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ) {
        repository.saveProfile(id, name, endpoint, model, apiKey, protocol)
    }
}

internal enum class OnboardingStep {
    WELCOME,
    MODEL,
}

@Immutable
internal data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val selectedPreset: ModelPresetItem = BUILTIN_MODEL_PRESETS.first(),
    val endpoint: String = BUILTIN_MODEL_PRESETS.first().endpoint,
    val model: String = BUILTIN_MODEL_PRESETS.first().model,
    val protocol: String = BUILTIN_MODEL_PRESETS.first().protocol,
    val apiKey: String = "",
    val busy: Boolean = false,
    val testing: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val showWirelessSheet: Boolean = false,
)

internal sealed interface OnboardingAction {
    data object ProceedToModelSetup : OnboardingAction
    data object Skip : OnboardingAction
    data class SelectPreset(val preset: ModelPresetItem) : OnboardingAction
    data class UpdateEndpoint(val value: String) : OnboardingAction
    data class UpdateModel(val value: String) : OnboardingAction
    data class UpdateApiKey(val value: String) : OnboardingAction
    data object TestConnection : OnboardingAction
    data object SaveAndFinish : OnboardingAction
    data object OpenWirelessSheet : OnboardingAction
    data object DismissWirelessSheet : OnboardingAction
}

internal sealed interface OnboardingEffect {
    data object Finished : OnboardingEffect
}

/**
 * UDF ViewModel managing first-run onboarding welcome flow, model preset selection,
 * connection verification, and Keystore-encrypted credential save.
 */
internal class OnboardingViewModel(
    private val modelPort: OnboardingModelPort,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _effects = Channel<OnboardingEffect>(Channel.BUFFERED)
    val effects: Flow<OnboardingEffect> = _effects.receiveAsFlow()

    fun onAction(action: OnboardingAction) {
        when (action) {
            OnboardingAction.ProceedToModelSetup -> _uiState.update { it.copy(step = OnboardingStep.MODEL) }
            OnboardingAction.Skip -> _effects.trySend(OnboardingEffect.Finished)
            is OnboardingAction.SelectPreset -> _uiState.update {
                it.copy(
                    selectedPreset = action.preset,
                    endpoint = action.preset.endpoint,
                    model = action.preset.model,
                    protocol = action.preset.protocol,
                )
            }
            is OnboardingAction.UpdateEndpoint -> _uiState.update { it.copy(endpoint = action.value) }
            is OnboardingAction.UpdateModel -> _uiState.update { it.copy(model = action.value) }
            is OnboardingAction.UpdateApiKey -> _uiState.update { it.copy(apiKey = action.value) }
            OnboardingAction.TestConnection -> testConnection()
            OnboardingAction.SaveAndFinish -> saveAndFinish()
            OnboardingAction.OpenWirelessSheet -> _uiState.update { it.copy(showWirelessSheet = true) }
            OnboardingAction.DismissWirelessSheet -> _uiState.update { it.copy(showWirelessSheet = false) }
        }
    }

    private fun testConnection() {
        val current = _uiState.value
        if (current.busy || current.testing) return
        viewModelScope.launch {
            _uiState.update { it.copy(testing = true, error = null, notice = null) }
            runCatching {
                modelPort.testConnection(
                    endpoint = current.endpoint,
                    model = current.model,
                    apiKey = current.apiKey,
                    protocol = current.protocol,
                )
            }.onSuccess { ms ->
                _uiState.update {
                    it.copy(
                        testing = false,
                        notice = "✓ 连接成功（${ms}ms），可以安心保存！",
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        testing = false,
                        error = err.message ?: "连接失败，请核对地址与 API Key。",
                    )
                }
            }
        }
    }

    private fun saveAndFinish() {
        val current = _uiState.value
        if (current.busy || current.testing) return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, notice = null) }
            runCatching {
                modelPort.saveProfile(
                    id = current.selectedPreset.id,
                    name = current.selectedPreset.name,
                    endpoint = current.endpoint,
                    model = current.model,
                    apiKey = current.apiKey,
                    protocol = current.protocol,
                )
            }.onSuccess {
                _uiState.update { it.copy(busy = false) }
                _effects.trySend(OnboardingEffect.Finished)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        busy = false,
                        error = err.message ?: "请检查 API 地址与有效的 API Key。",
                    )
                }
            }
        }
    }
}
