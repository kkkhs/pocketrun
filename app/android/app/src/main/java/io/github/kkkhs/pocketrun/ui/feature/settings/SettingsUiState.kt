package io.github.kkkhs.pocketrun.ui.feature.settings

import androidx.compose.runtime.Immutable
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary

internal data class ModelPresetItem(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val protocol: String,
)

internal val BUILTIN_MODEL_PRESETS = listOf(
    ModelPresetItem(
        id = "qwen_omni",
        name = "通义 Qwen 3.8 Omni（识图）",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-omni-flash",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "qwen_flash",
        name = "通义 Qwen 3.8",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-flash",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "qwen_max",
        name = "通义 Qwen 3.8 Max",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-max",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "gemini_flash",
        name = "Gemini 2.5 Flash（识图）",
        endpoint = "https://generativelanguage.googleapis.com/v1beta/openai",
        model = "gemini-2.5-flash",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "deepseek",
        name = "DeepSeek Chat",
        endpoint = "https://api.deepseek.com/v1",
        model = "deepseek-chat",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "openai",
        name = "OpenAI GPT-4o",
        endpoint = "https://api.openai.com/v1",
        model = "gpt-4o-mini",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "anthropic",
        name = "Claude Sonnet",
        endpoint = "https://api.anthropic.com",
        model = "claude-sonnet-4-5",
        protocol = "anthropic",
    ),
)

@Immutable
internal data class SettingsUiState(
    val modelConfig: ModelConfigUi = ModelConfigUi(),
    val profiles: List<ModelProfileSummary> = emptyList(),
    val approvalMode: ChatApprovalMode = ChatApprovalMode.AUTO_SAFE,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val developerMode: Boolean = false,
    val virtualDisplayReady: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val liveScreenActive: Boolean = false,
    val liveScreenStageLabel: String = "",
    val appControlMode: AppControlMode = AppControlMode.AUTO,
    val showCursorOverlay: Boolean = true,
    val showCaptionOverlay: Boolean = true,
    val liveVoicePlayback: Boolean = true,
    val profileId: String = "",
    val profileName: String = "",
    val endpoint: String = ModelConfigUi().endpoint,
    val model: String = ModelConfigUi().model,
    val protocol: String = ModelConfigUi().protocol,
    val apiKey: String = "",
    val busy: Boolean = false,
    val testing: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val pendingDeleteProfile: ModelProfileSummary? = null,
)

internal sealed interface SettingsAction {
    data class SelectPreset(val preset: ModelPresetItem) : SettingsAction
    data class UpdateProfileName(val value: String) : SettingsAction
    data class UpdateEndpoint(val value: String) : SettingsAction
    data class UpdateModel(val value: String) : SettingsAction
    data class UpdateProtocol(val value: String) : SettingsAction
    data class UpdateApiKey(val value: String) : SettingsAction
    data object TestConnection : SettingsAction
    data object SaveModelProfile : SettingsAction
    data class ActivateProfile(val profile: ModelProfileSummary) : SettingsAction
    data class RequestDeleteProfile(val profile: ModelProfileSummary) : SettingsAction
    data object CancelDeleteProfile : SettingsAction
    data object ConfirmDeleteProfile : SettingsAction
    data class SelectApprovalMode(val mode: ChatApprovalMode) : SettingsAction
    data class SelectThemePreference(val preference: ThemePreference) : SettingsAction
    data class SelectAppControlMode(val mode: AppControlMode) : SettingsAction
    data class SetShowCursorOverlay(val enabled: Boolean) : SettingsAction
    data class SetShowCaptionOverlay(val enabled: Boolean) : SettingsAction
    data class SetLiveVoicePlayback(val enabled: Boolean) : SettingsAction
    data class SetDeveloperMode(val enabled: Boolean) : SettingsAction
}

internal fun settingsProfileHint(model: String): String = when {
    model.contains("omni", ignoreCase = true) || model.contains("vl", ignoreCase = true) ||
        model.contains("gemini", ignoreCase = true) || model.contains("gpt-4o", ignoreCase = true) ->
        "多模态 · 支持识图、联网与日常对话"
    model.contains("max", ignoreCase = true) || model.contains("pro", ignoreCase = true) ||
        model.contains("sonnet", ignoreCase = true) || model.contains("opus", ignoreCase = true) ->
        "深度思考 · 适合复杂分析与长任务"
    model.contains("flash", ignoreCase = true) || model.contains("mini", ignoreCase = true) ->
        "极速响应 · 适合日常问答与联网调研"
    else -> "智能通用模式"
}
