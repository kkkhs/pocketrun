package io.github.kkkhs.pocketrun.domain.chat

import io.github.kkkhs.pocketrun.core.preferences.PreferencesStorage
import io.github.kkkhs.pocketrun.domain.model.ModelCredentialStorage
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings

internal data class DefaultModelSeedConfig(
    val endpoint: String = "",
    val model: String = "",
    val apiKey: String = "",
    val protocol: String = "openai",
    val debugBuild: Boolean = false,
)

/**
 * Debug-injectable default model seeder that populates an initial model profile from
 * build-time configuration unless the user explicitly cleared all saved profiles.
 */
internal class BuildDefaultModelSeeder(
    private val seedStorage: PreferencesStorage,
    private val modelStorage: ModelCredentialStorage,
    private val config: DefaultModelSeedConfig,
    private val onWarning: (String) -> Unit = {},
) {
    fun seedIfNeeded(): Boolean {
        if (seedStorage.getBoolean(KEY_USER_CLEARED_MODEL, false)) return false
        val endpoint = config.endpoint.trim()
        val model = config.model.trim()
        val apiKey = config.apiKey.trim()
        if (endpoint.isEmpty() || model.isEmpty() || apiKey.isEmpty()) return false
        val protocol = config.protocol.trim().ifEmpty { "openai" }
        val targetSignature = "$endpoint|$model|$protocol"
        val lastSeeded = seedStorage.getString(KEY_LAST_SEEDED_TARGET, null)
        val existing = runCatching { modelStorage.load() }.getOrNull()
        val replaceStaleLoopback = existing != null &&
            existing.settings.endpoint.startsWith("http://127.0.0.1") &&
            endpoint.startsWith("https://")
        val targetUpgraded = lastSeeded != targetSignature
        if (existing != null && !replaceStaleLoopback && !targetUpgraded) return false

        return runCatching {
            val parsedProtocol = ModelProtocol.fromWireName(protocol)
            val primarySettings = ModelSettings(
                endpoint = endpoint,
                model = model,
                protocol = parsedProtocol,
                debugBuild = config.debugBuild,
            )
            val lowerHost = endpoint.lowercase()
            if ((lowerHost.contains("maas.aliyuncs.com") || lowerHost.contains("dashscope.aliyuncs.com")) &&
                model == "qwen3.8-flash"
            ) {
                modelStorage.saveProfile(
                    id = "qwen_max",
                    name = "通义 Qwen 3.8 Max",
                    settings = ModelSettings(
                        endpoint = endpoint,
                        model = "qwen3.8-max",
                        protocol = parsedProtocol,
                        debugBuild = config.debugBuild,
                    ),
                    suppliedKey = apiKey,
                )
            }
            modelStorage.saveProfile("", "", primarySettings, apiKey)
            seedStorage.putString(KEY_LAST_SEEDED_TARGET, targetSignature)
            true
        }.onFailure { error ->
            onWarning("Skipped invalid build-time default model configuration: ${error.message}")
        }.getOrDefault(false)
    }

    fun markUserCleared(cleared: Boolean) {
        seedStorage.putBoolean(KEY_USER_CLEARED_MODEL, cleared)
    }

    companion object {
        const val PREFS_NAME = "pocketrun_model_seed"
        const val KEY_USER_CLEARED_MODEL = "user_cleared_model"
        const val KEY_LAST_SEEDED_TARGET = "last_seeded_target"
    }
}
