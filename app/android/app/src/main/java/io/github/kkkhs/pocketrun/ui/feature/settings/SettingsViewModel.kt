package io.github.kkkhs.pocketrun.ui.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow model profile mutation/test contract for pure-JVM testing of [SettingsViewModel]. */
internal interface SettingsModelPort {
    val modelConfig: StateFlow<ModelConfigUi>
    val modelProfiles: StateFlow<List<ModelProfileSummary>>
    suspend fun saveProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    )

    suspend fun testConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long

    suspend fun activateProfile(id: String)
    suspend fun deleteProfile(id: String)
}

internal class RepositorySettingsModelPort(
    private val repository: ModelConfigRepository,
) : SettingsModelPort {
    override val modelConfig: StateFlow<ModelConfigUi> get() = repository.modelConfig
    override val modelProfiles: StateFlow<List<ModelProfileSummary>> get() = repository.modelProfiles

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

    override suspend fun testConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ): Long = repository.testConnection(endpoint, model, apiKey, protocol)

    override suspend fun activateProfile(id: String) {
        repository.activateProfile(id)
    }

    override suspend fun deleteProfile(id: String) {
        repository.deleteProfile(id)
    }
}

/** Narrow preference mutation contract for pure-JVM testing of [SettingsViewModel]. */
internal interface SettingsPreferencesPort {
    val approvalMode: StateFlow<ChatApprovalMode>
    val themePreference: StateFlow<ThemePreference>
    val developerMode: StateFlow<Boolean>
    val appControlMode: StateFlow<AppControlMode>
    val showCursorOverlay: StateFlow<Boolean>
    val showCaptionOverlay: StateFlow<Boolean>
    val liveVoicePlayback: StateFlow<Boolean>

    fun setApprovalMode(mode: ChatApprovalMode)
    fun setThemePreference(preference: ThemePreference)
    fun setDeveloperMode(enabled: Boolean)
    fun setAppControlMode(mode: AppControlMode)
    fun setShowCursorOverlay(enabled: Boolean)
    fun setShowCaptionOverlay(enabled: Boolean)
    fun setLiveVoicePlayback(enabled: Boolean)
}

internal class RepositorySettingsPreferencesPort(
    private val preferences: AppPreferencesRepository,
    private val onApprovalModeChanged: (ChatApprovalMode) -> Unit,
) : SettingsPreferencesPort {
    override val approvalMode: StateFlow<ChatApprovalMode> get() = preferences.approvalMode
    override val themePreference: StateFlow<ThemePreference> get() = preferences.themePreference
    override val developerMode: StateFlow<Boolean> get() = preferences.developerMode
    override val appControlMode: StateFlow<AppControlMode> get() = preferences.appControlMode
    override val showCursorOverlay: StateFlow<Boolean> get() = preferences.showCursorOverlay
    override val showCaptionOverlay: StateFlow<Boolean> get() = preferences.showCaptionOverlay
    override val liveVoicePlayback: StateFlow<Boolean> get() = preferences.liveVoicePlayback

    override fun setApprovalMode(mode: ChatApprovalMode) = onApprovalModeChanged(mode)
    override fun setThemePreference(preference: ThemePreference) = preferences.setThemePreference(preference)
    override fun setDeveloperMode(enabled: Boolean) = preferences.setDeveloperMode(enabled)
    override fun setAppControlMode(mode: AppControlMode) = preferences.setAppControlMode(mode)
    override fun setShowCursorOverlay(enabled: Boolean) = preferences.setShowCursorOverlay(enabled)
    override fun setShowCaptionOverlay(enabled: Boolean) = preferences.setShowCaptionOverlay(enabled)
    override fun setLiveVoicePlayback(enabled: Boolean) = preferences.setLiveVoicePlayback(enabled)
}

private data class SettingsLocalState(
    val profileId: String = "",
    val profileName: String = "",
    val endpoint: String = "",
    val model: String = "",
    val protocol: String = "",
    val apiKey: String = "",
    val busy: Boolean = false,
    val testing: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val pendingDeleteProfile: ModelProfileSummary? = null,
)

private data class SettingsCorePrefs(
    val approvalMode: ChatApprovalMode,
    val themePreference: ThemePreference,
    val developerMode: Boolean,
    val appControlMode: AppControlMode,
)

private data class SettingsPrefsSlice(
    val approvalMode: ChatApprovalMode,
    val themePreference: ThemePreference,
    val developerMode: Boolean,
    val appControlMode: AppControlMode,
    val showCursorOverlay: Boolean,
    val showCaptionOverlay: Boolean,
    val liveVoicePlayback: Boolean,
)

private data class SettingsEnvSlice(
    val virtualDisplayReady: Boolean,
    val accessibilityConnected: Boolean,
    val liveScreenActive: Boolean,
    val liveScreenStageLabel: String,
)

/**
 * UDF ViewModel managing encrypted model profiles, connection testing, approval/theme/control preferences,
 * and live engine readiness status in Settings.
 */
internal class SettingsViewModel(
    private val modelPort: SettingsModelPort,
    private val preferencesPort: SettingsPreferencesPort,
    private val readinessFlow: StateFlow<AndroidHostReadiness>,
    private val accessibilityStateFlow: StateFlow<AccessibilityServiceState>,
    private val liveScreenStateFlow: StateFlow<LiveScreenUiState>,
) : ViewModel() {
    private val initialConfig = modelPort.modelConfig.value
    private val localState = MutableStateFlow(
        SettingsLocalState(
            endpoint = initialConfig.endpoint,
            model = initialConfig.model,
            protocol = initialConfig.protocol,
        ),
    )

    private val prefsCoreSlice = combine(
        preferencesPort.approvalMode,
        preferencesPort.themePreference,
        preferencesPort.developerMode,
        preferencesPort.appControlMode,
    ) { approval, theme, dev, control ->
        SettingsCorePrefs(approval, theme, dev, control)
    }

    private val prefsSlice = combine(
        prefsCoreSlice,
        preferencesPort.showCursorOverlay,
        preferencesPort.showCaptionOverlay,
        preferencesPort.liveVoicePlayback,
    ) { core, cursor, caption, tts ->
        SettingsPrefsSlice(
            approvalMode = core.approvalMode,
            themePreference = core.themePreference,
            developerMode = core.developerMode,
            appControlMode = core.appControlMode,
            showCursorOverlay = cursor,
            showCaptionOverlay = caption,
            liveVoicePlayback = tts,
        )
    }

    private val envSlice = combine(
        readinessFlow,
        accessibilityStateFlow,
        liveScreenStateFlow,
    ) { readiness, a11y, live ->
        SettingsEnvSlice(
            virtualDisplayReady = readiness.virtualDisplayReady,
            accessibilityConnected = a11y.connected,
            liveScreenActive = live.active,
            liveScreenStageLabel = live.stageLabel,
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        modelPort.modelConfig,
        modelPort.modelProfiles,
        prefsSlice,
        envSlice,
        localState,
    ) { config, profiles, prefs, env, local ->
        SettingsUiState(
            modelConfig = config,
            profiles = profiles,
            approvalMode = prefs.approvalMode,
            themePreference = prefs.themePreference,
            developerMode = prefs.developerMode,
            virtualDisplayReady = env.virtualDisplayReady,
            accessibilityConnected = env.accessibilityConnected,
            liveScreenActive = env.liveScreenActive,
            liveScreenStageLabel = env.liveScreenStageLabel,
            appControlMode = prefs.appControlMode,
            showCursorOverlay = prefs.showCursorOverlay,
            showCaptionOverlay = prefs.showCaptionOverlay,
            liveVoicePlayback = prefs.liveVoicePlayback,
            profileId = local.profileId,
            profileName = local.profileName,
            endpoint = local.endpoint,
            model = local.model,
            protocol = local.protocol,
            apiKey = local.apiKey,
            busy = local.busy,
            testing = local.testing,
            notice = local.notice,
            error = local.error,
            pendingDeleteProfile = local.pendingDeleteProfile,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            modelConfig = initialConfig,
            profiles = modelPort.modelProfiles.value,
            approvalMode = preferencesPort.approvalMode.value,
            themePreference = preferencesPort.themePreference.value,
            developerMode = preferencesPort.developerMode.value,
            virtualDisplayReady = readinessFlow.value.virtualDisplayReady,
            accessibilityConnected = accessibilityStateFlow.value.connected,
            liveScreenActive = liveScreenStateFlow.value.active,
            liveScreenStageLabel = liveScreenStateFlow.value.stageLabel,
            appControlMode = preferencesPort.appControlMode.value,
            showCursorOverlay = preferencesPort.showCursorOverlay.value,
            showCaptionOverlay = preferencesPort.showCaptionOverlay.value,
            liveVoicePlayback = preferencesPort.liveVoicePlayback.value,
            endpoint = initialConfig.endpoint,
            model = initialConfig.model,
            protocol = initialConfig.protocol,
        ),
    )

    init {
        viewModelScope.launch {
            var lastEndpoint = initialConfig.endpoint
            var lastModel = initialConfig.model
            var lastProtocol = initialConfig.protocol
            modelPort.modelConfig.collect { cfg ->
                localState.update { current ->
                    current.copy(
                        endpoint = if (cfg.endpoint != lastEndpoint) cfg.endpoint else current.endpoint,
                        model = if (cfg.model != lastModel) cfg.model else current.model,
                        protocol = if (cfg.protocol != lastProtocol) cfg.protocol else current.protocol,
                    )
                }
                lastEndpoint = cfg.endpoint
                lastModel = cfg.model
                lastProtocol = cfg.protocol
            }
        }
    }

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.SelectPreset -> localState.update {
                it.copy(
                    profileId = action.preset.id,
                    profileName = action.preset.name,
                    endpoint = action.preset.endpoint,
                    model = action.preset.model,
                    protocol = action.preset.protocol,
                )
            }
            is SettingsAction.UpdateProfileName -> localState.update { it.copy(profileName = action.value) }
            is SettingsAction.UpdateEndpoint -> localState.update { it.copy(endpoint = action.value) }
            is SettingsAction.UpdateModel -> localState.update { it.copy(model = action.value) }
            is SettingsAction.UpdateProtocol -> localState.update { it.copy(protocol = action.value) }
            is SettingsAction.UpdateApiKey -> localState.update { it.copy(apiKey = action.value) }
            SettingsAction.TestConnection -> testConnection()
            SettingsAction.SaveModelProfile -> saveModelProfile()
            is SettingsAction.ActivateProfile -> activateProfile(action.profile)
            is SettingsAction.RequestDeleteProfile -> localState.update { it.copy(pendingDeleteProfile = action.profile) }
            SettingsAction.CancelDeleteProfile -> localState.update { it.copy(pendingDeleteProfile = null) }
            SettingsAction.ConfirmDeleteProfile -> confirmDeleteProfile()
            is SettingsAction.SelectApprovalMode -> preferencesPort.setApprovalMode(action.mode)
            is SettingsAction.SelectThemePreference -> preferencesPort.setThemePreference(action.preference)
            is SettingsAction.SelectAppControlMode -> preferencesPort.setAppControlMode(action.mode)
            is SettingsAction.SetShowCursorOverlay -> preferencesPort.setShowCursorOverlay(action.enabled)
            is SettingsAction.SetShowCaptionOverlay -> preferencesPort.setShowCaptionOverlay(action.enabled)
            is SettingsAction.SetLiveVoicePlayback -> preferencesPort.setLiveVoicePlayback(action.enabled)
            is SettingsAction.SetDeveloperMode -> preferencesPort.setDeveloperMode(action.enabled)
        }
    }

    private fun testConnection() {
        val form = localState.value
        if (form.busy || form.testing) return
        viewModelScope.launch {
            localState.update { it.copy(testing = true, error = null, notice = null) }
            runCatching {
                modelPort.testConnection(
                    endpoint = form.endpoint,
                    model = form.model,
                    apiKey = form.apiKey,
                    protocol = form.protocol,
                )
            }.onSuccess { ms ->
                localState.update {
                    it.copy(
                        testing = false,
                        notice = "✓ 连接成功（${ms}ms），接口与密钥均可正常使用。",
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                localState.update {
                    it.copy(
                        testing = false,
                        error = err.message ?: "连接测试失败，请检查地址与密钥。",
                    )
                }
            }
        }
    }

    private fun saveModelProfile() {
        val form = localState.value
        if (form.busy || form.testing) return
        viewModelScope.launch {
            localState.update { it.copy(busy = true, error = null, notice = null) }
            runCatching {
                modelPort.saveProfile(
                    id = form.profileId,
                    name = form.profileName.ifBlank { form.model.trim() },
                    endpoint = form.endpoint,
                    model = form.model,
                    apiKey = form.apiKey,
                    protocol = form.protocol,
                )
            }.onSuccess {
                localState.update {
                    it.copy(
                        busy = false,
                        apiKey = "",
                        notice = "已使用 Android Keystore 加密保存并激活。",
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                localState.update {
                    it.copy(
                        busy = false,
                        error = err.message ?: "保存失败。",
                    )
                }
            }
        }
    }

    private fun activateProfile(profile: ModelProfileSummary) {
        if (localState.value.busy) return
        viewModelScope.launch {
            localState.update { it.copy(busy = true, error = null) }
            runCatching { modelPort.activateProfile(profile.id) }
                .onSuccess {
                    localState.update {
                        it.copy(
                            busy = false,
                            notice = "已切换到 ${profile.name.ifBlank { profile.settings.model }}",
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(busy = false, error = err.message) }
                }
        }
    }

    private fun confirmDeleteProfile() {
        val target = localState.value.pendingDeleteProfile ?: return
        localState.update { it.copy(pendingDeleteProfile = null) }
        viewModelScope.launch {
            localState.update { it.copy(busy = true) }
            runCatching { modelPort.deleteProfile(target.id) }
                .onSuccess { localState.update { it.copy(busy = false) } }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    localState.update { it.copy(busy = false, error = err.message) }
                }
        }
    }
}
