package io.github.kkkhs.pocketrun

import io.github.kkkhs.pocketrun.taskhost.ModelSettings

data class ModelConfigUi(
    val endpoint: String = ModelSettings.DEFAULT.endpoint,
    val model: String = ModelSettings.DEFAULT.model,
    val hasCredential: Boolean = false,
    val protocol: String = ModelSettings.DEFAULT.protocol.wireName,
)

data class WorkspaceFileItem(
    val path: String,
    val bytes: Long,
)

data class WorkspaceFileContentUi(
    val path: String,
    val content: String,
    val bytes: Int,
    val sha256: String,
)

data class ClipboardSuggestion(
    val hash: String,
    val isUrl: Boolean,
    val label: String,
    val prompt: String,
)

enum class ThemePreference(val wireName: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromWire(value: String?): ThemePreference = entries.firstOrNull { it.wireName == value } ?: SYSTEM
    }
}
