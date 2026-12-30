package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.LiveVoiceScreenController
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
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

/** Narrow live-screen session control contract enabling pure-JVM testing of [LiveScreenViewModel]. */
internal interface LiveScreenSessionPort {
    val state: StateFlow<LiveScreenUiState>
    fun startSession(minimizeToHome: Boolean): Boolean
    fun stopSession(reason: String)
}

internal class ControllerLiveScreenSessionPort(
    private val controller: LiveVoiceScreenController,
) : LiveScreenSessionPort {
    override val state: StateFlow<LiveScreenUiState> get() = controller.state
    override fun startSession(minimizeToHome: Boolean): Boolean = controller.startSession(minimizeToHome)
    override fun stopSession(reason: String) = controller.stopSession(reason)
}

/** Narrow overlay & playback toggle contract for [LiveScreenViewModel]. */
internal interface LiveScreenPrefsPort {
    val showCursorOverlay: StateFlow<Boolean>
    val showCaptionOverlay: StateFlow<Boolean>
    val liveVoicePlayback: StateFlow<Boolean>
    fun setShowCursorOverlay(enabled: Boolean)
    fun setShowCaptionOverlay(enabled: Boolean)
    fun setLiveVoicePlayback(enabled: Boolean)
}

internal class RepositoryLiveScreenPrefsPort(
    private val preferences: AppPreferencesRepository,
) : LiveScreenPrefsPort {
    override val showCursorOverlay: StateFlow<Boolean> get() = preferences.showCursorOverlay
    override val showCaptionOverlay: StateFlow<Boolean> get() = preferences.showCaptionOverlay
    override val liveVoicePlayback: StateFlow<Boolean> get() = preferences.liveVoicePlayback
    override fun setShowCursorOverlay(enabled: Boolean) = preferences.setShowCursorOverlay(enabled)
    override fun setShowCaptionOverlay(enabled: Boolean) = preferences.setShowCaptionOverlay(enabled)
    override fun setLiveVoicePlayback(enabled: Boolean) = preferences.setLiveVoicePlayback(enabled)
}

@Immutable
internal data class LiveScreenSheetUiState(
    val accessibilityConnected: Boolean = false,
    val liveActive: Boolean = false,
    val liveStageLabel: String = "",
    val hasModelCredential: Boolean = false,
    val showCursorOverlay: Boolean = true,
    val showCaptionOverlay: Boolean = true,
    val liveVoicePlayback: Boolean = true,
    val micGranted: Boolean = false,
    val hint: String? = null,
)

internal sealed interface LiveScreenAction {
    data object RefreshReadiness : LiveScreenAction
    data object OpenAccessibilitySettings : LiveScreenAction
    data class UpdateMicPermission(val granted: Boolean, val userDeclined: Boolean = false) : LiveScreenAction
    data class SetShowCursorOverlay(val enabled: Boolean) : LiveScreenAction
    data class SetShowCaptionOverlay(val enabled: Boolean) : LiveScreenAction
    data class SetLiveVoicePlayback(val enabled: Boolean) : LiveScreenAction
    data object StartSession : LiveScreenAction
    data object StopSession : LiveScreenAction
}

internal sealed interface LiveScreenEffect {
    data object Dismiss : LiveScreenEffect
}

private data class LiveScreenLocalState(
    val micGranted: Boolean = false,
    val hint: String? = null,
)

private data class LiveScreenToggleSlice(
    val showCursorOverlay: Boolean,
    val showCaptionOverlay: Boolean,
    val liveVoicePlayback: Boolean,
)

/**
 * UDF ViewModel driving [LiveScreenSheet] readiness checks, accessibility launch,
 * overlay toggles, and zero-ADB live screen session lifecycle.
 */
internal class LiveScreenViewModel(
    private val accessibilityStateFlow: StateFlow<AccessibilityServiceState>,
    private val sessionPort: LiveScreenSessionPort,
    private val modelConfigFlow: StateFlow<ModelConfigUi>,
    private val prefsPort: LiveScreenPrefsPort,
    private val readinessRefresher: suspend () -> Unit,
    private val openAccessibilitySettings: () -> Boolean,
) : ViewModel() {
    private val localState = MutableStateFlow(LiveScreenLocalState())

    private val _effects = Channel<LiveScreenEffect>(Channel.BUFFERED)
    val effects: Flow<LiveScreenEffect> = _effects.receiveAsFlow()

    private val toggleSlice = combine(
        prefsPort.showCursorOverlay,
        prefsPort.showCaptionOverlay,
        prefsPort.liveVoicePlayback,
    ) { cursor, caption, tts ->
        LiveScreenToggleSlice(cursor, caption, tts)
    }

    val uiState: StateFlow<LiveScreenSheetUiState> = combine(
        accessibilityStateFlow,
        sessionPort.state,
        modelConfigFlow,
        toggleSlice,
        localState,
    ) { a11y, live, modelConfig, toggles, local ->
        LiveScreenSheetUiState(
            accessibilityConnected = a11y.connected,
            liveActive = live.active,
            liveStageLabel = live.stageLabel,
            hasModelCredential = modelConfig.hasCredential,
            showCursorOverlay = toggles.showCursorOverlay,
            showCaptionOverlay = toggles.showCaptionOverlay,
            liveVoicePlayback = toggles.liveVoicePlayback,
            micGranted = local.micGranted,
            hint = local.hint,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LiveScreenSheetUiState(
            accessibilityConnected = accessibilityStateFlow.value.connected,
            liveActive = sessionPort.state.value.active,
            liveStageLabel = sessionPort.state.value.stageLabel,
            hasModelCredential = modelConfigFlow.value.hasCredential,
            showCursorOverlay = prefsPort.showCursorOverlay.value,
            showCaptionOverlay = prefsPort.showCaptionOverlay.value,
            liveVoicePlayback = prefsPort.liveVoicePlayback.value,
        ),
    )

    fun onAction(action: LiveScreenAction) {
        when (action) {
            LiveScreenAction.RefreshReadiness -> {
                viewModelScope.launch {
                    runCatching { readinessRefresher() }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }
            LiveScreenAction.OpenAccessibilitySettings -> {
                openAccessibilitySettings()
            }
            is LiveScreenAction.UpdateMicPermission -> {
                localState.update {
                    it.copy(
                        micGranted = action.granted,
                        hint = if (!action.granted && action.userDeclined) {
                            "未授予麦克风权限也没关系，悬浮窗里仍可点「看当前屏」或「打字」控机。"
                        } else if (action.granted) {
                            null
                        } else {
                            it.hint
                        },
                    )
                }
            }
            is LiveScreenAction.SetShowCursorOverlay -> prefsPort.setShowCursorOverlay(action.enabled)
            is LiveScreenAction.SetShowCaptionOverlay -> prefsPort.setShowCaptionOverlay(action.enabled)
            is LiveScreenAction.SetLiveVoicePlayback -> prefsPort.setLiveVoicePlayback(action.enabled)
            LiveScreenAction.StartSession -> startSession()
            LiveScreenAction.StopSession -> {
                sessionPort.stopSession("已手动停止实时看屏")
                _effects.trySend(LiveScreenEffect.Dismiss)
            }
        }
    }

    private fun startSession() {
        if (!modelConfigFlow.value.hasCredential) {
            localState.update { it.copy(hint = "请先在「设置与模型」中配置并保存模型 API Key。") }
            return
        }
        if (sessionPort.startSession(minimizeToHome = true)) {
            localState.update { it.copy(hint = null) }
            _effects.trySend(LiveScreenEffect.Dismiss)
        } else {
            localState.update {
                it.copy(hint = "未能连接无障碍服务，请重新开关一次「PocketRun 屏幕与手势助手」。")
            }
        }
    }
}
