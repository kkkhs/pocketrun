package io.github.kkkhs.pocketrun.taskhost

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class ModelProfileSummary(
    val id: String,
    val name: String,
    val settings: ModelSettings,
    val active: Boolean,
)

/** App-private, no-backup encrypted configuration supporting multiple saved profiles. No JS read API ever returns apiKey. */
internal class ModelCredentialStore(
    context: Context,
    private val alias: String = ALIAS,
    private val debugBuild: Boolean = false,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "model-config.bin"))
    private val lock = Any()

    private data class StoredProfile(
        val id: String,
        val name: String,
        val settings: ModelSettings,
        val apiKey: String,
    )

    private data class StoreEnvelope(
        val activeId: String?,
        val profiles: List<StoredProfile>,
    )

    fun load(): ModelCredential? = synchronized(lock) {
        val env = readEnvelopeLocked() ?: return null
        val active = env.profiles.firstOrNull { it.id == env.activeId } ?: env.profiles.firstOrNull() ?: return null
        ModelCredential(active.settings, active.apiKey)
    }

    fun listProfiles(): List<ModelProfileSummary> = synchronized(lock) {
        val env = readEnvelopeLocked() ?: return emptyList()
        val activeId = env.activeId ?: env.profiles.firstOrNull()?.id
        env.profiles.map { p ->
            ModelProfileSummary(
                id = p.id,
                name = p.name,
                settings = p.settings,
                active = p.id == activeId,
            )
        }
    }

    fun save(settings: ModelSettings, suppliedKey: String) = synchronized(lock) {
        val env = runCatching { readEnvelopeLocked() }.getOrNull()
        val matched = env?.profiles?.firstOrNull {
            it.settings.endpoint == settings.endpoint && it.settings.model == settings.model
        } ?: env?.profiles?.firstOrNull { it.id == env.activeId }
        val targetId = matched?.id ?: deriveProfileId(settings)
        val targetName = matched?.name ?: deriveProfileName(settings)
        saveProfileLocked(targetId, targetName, settings, suppliedKey)
    }

    fun saveProfile(
        id: String,
        name: String,
        settings: ModelSettings,
        suppliedKey: String,
    ): List<ModelProfileSummary> = synchronized(lock) {
        val cleanId = sanitizeId(id).ifEmpty { deriveProfileId(settings) }
        val cleanName = name.trim().take(32).ifEmpty { deriveProfileName(settings) }
        saveProfileLocked(cleanId, cleanName, settings, suppliedKey)
        listProfiles()
    }

    fun activateProfile(id: String): ModelCredential = synchronized(lock) {
        val env = readEnvelopeLocked() ?: throw IllegalStateException("MODEL_CREDENTIAL_REQUIRED")
        val target = env.profiles.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("MODEL_PROFILE_NOT_FOUND")
        writeEnvelopeLocked(StoreEnvelope(activeId = target.id, profiles = env.profiles))
        ModelCredential(target.settings, target.apiKey)
    }

    fun deleteProfile(id: String): List<ModelProfileSummary> = synchronized(lock) {
        val env = readEnvelopeLocked() ?: return emptyList()
        val remaining = env.profiles.filterNot { it.id == id }
        if (remaining.isEmpty()) {
            EncryptedSnapshotFile.clear(file, alias)
            return emptyList()
        }
        val nextActive = if (env.activeId == id) remaining.first().id else env.activeId
        writeEnvelopeLocked(StoreEnvelope(activeId = nextActive, profiles = remaining))
        listProfiles()
    }

    fun clear() = synchronized(lock) { EncryptedSnapshotFile.clear(file, alias) }

    private fun saveProfileLocked(
        id: String,
        name: String,
        settings: ModelSettings,
        suppliedKey: String,
    ) {
        val env = runCatching { readEnvelopeLocked() }.getOrNull()
        val existingList = env?.profiles.orEmpty()
        val existing = existingList.firstOrNull { it.id == id }
        val credential = if (suppliedKey.isEmpty()) {
            existing?.apiKey ?: loadActiveFallback(env)?.apiKey
                ?: throw IllegalStateException("MODEL_CREDENTIAL_REQUIRED")
        } else {
            suppliedKey
        }
        ModelSettings.validateCredential(credential)
        val updatedEntry = StoredProfile(id = id, name = name, settings = settings, apiKey = credential)
        val nextProfiles = buildList {
            var replaced = false
            for (item in existingList) {
                if (item.id == id) {
                    add(updatedEntry)
                    replaced = true
                } else {
                    add(item)
                }
            }
            if (!replaced) {
                require(size < MAX_PROFILES) { "MODEL_PROFILE_LIMIT" }
                add(updatedEntry)
            }
        }
        writeEnvelopeLocked(StoreEnvelope(activeId = id, profiles = nextProfiles))
    }

    private fun loadActiveFallback(env: StoreEnvelope?): StoredProfile? {
        if (env == null) return null
        return env.profiles.firstOrNull { it.id == env.activeId } ?: env.profiles.firstOrNull()
    }

    private fun readEnvelopeLocked(): StoreEnvelope? {
        try {
            val decoded = EncryptedSnapshotFile.read(file, alias, AAD, MAX_FILE_BYTES - 29) ?: return null
            try {
                val root = JSONObject(String(decoded, Charsets.UTF_8))
                val profilesArr = root.optJSONArray("profiles")
                if (profilesArr != null && profilesArr.length() > 0) {
                    val profiles = mutableListOf<StoredProfile>()
                    for (i in 0 until profilesArr.length()) {
                        val obj = profilesArr.getJSONObject(i)
                        val protocol = ModelProtocol.fromWireName(obj.optString("protocol", "openai"))
                        val settings = ModelSettings(
                            endpoint = obj.getString("endpoint"),
                            model = obj.getString("model"),
                            protocol = protocol,
                            debugBuild = debugBuild,
                        )
                        val key = obj.getString("apiKey")
                        ModelSettings.validateCredential(key)
                        val id = sanitizeId(obj.optString("id")).ifEmpty { deriveProfileId(settings) }
                        val name = obj.optString("name").trim().ifEmpty { deriveProfileName(settings) }
                        profiles += StoredProfile(id = id, name = name, settings = settings, apiKey = key)
                    }
                    val activeId = root.optString("activeId").takeIf { id -> profiles.any { it.id == id } }
                        ?: profiles.first().id
                    return StoreEnvelope(activeId = activeId, profiles = profiles)
                }
                // Legacy single-profile schema upgrade on read.
                val protocol = ModelProtocol.fromWireName(root.optString("protocol", "anthropic"))
                val settings = ModelSettings(
                    endpoint = root.getString("endpoint"),
                    model = root.getString("model"),
                    protocol = protocol,
                    debugBuild = debugBuild,
                )
                val credential = root.getString("apiKey")
                ModelSettings.validateCredential(credential)
                val id = deriveProfileId(settings)
                return StoreEnvelope(
                    activeId = id,
                    profiles = listOf(StoredProfile(id, deriveProfileName(settings), settings, credential)),
                )
            } finally {
                decoded.fill(0)
            }
        } catch (_: Exception) {
            // Never include ciphertext, API key, SDK error body or attacker-controlled text.
            throw IllegalStateException("MODEL_CONFIG_CORRUPT")
        }
    }

    private fun writeEnvelopeLocked(env: StoreEnvelope) {
        val active = env.profiles.firstOrNull { it.id == env.activeId } ?: env.profiles.first()
        val arr = JSONArray()
        for (p in env.profiles) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("endpoint", p.settings.endpoint)
                    .put("model", p.settings.model)
                    .put("protocol", p.settings.protocol.wireName)
                    .put("apiKey", p.apiKey),
            )
        }
        val plaintext = JSONObject()
            .put("activeId", active.id)
            .put("profiles", arr)
            // Keep top-level mirror fields for seamless backwards compatibility.
            .put("endpoint", active.settings.endpoint)
            .put("model", active.settings.model)
            .put("protocol", active.settings.protocol.wireName)
            .put("apiKey", active.apiKey)
            .toString()
            .toByteArray(Charsets.UTF_8)
        try {
            EncryptedSnapshotFile.write(file, alias, AAD, plaintext, MAX_FILE_BYTES - 29)
        } finally {
            plaintext.fill(0)
        }
    }

    companion object {
        private const val ALIAS = "pocketrun.model-config.v1"
        private const val MAX_FILE_BYTES = 16_384
        private const val MAX_PROFILES = 8
        private val AAD = "pocketrun.model-config.v1".toByteArray(Charsets.UTF_8)

        private fun sanitizeId(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "").take(32)

        private fun deriveProfileId(settings: ModelSettings): String {
            val host = settings.endpoint.lowercase()
            val model = settings.model.lowercase()
            return when {
                host.contains("bigmodel.cn") -> "zhipu"
                host.contains("dashscope.aliyuncs.com") || host.contains("maas.aliyuncs.com") ->
                    if (model.contains("max")) "qwen_max" else "qwen"
                host.contains("modelscope.cn") -> "modelscope"
                host.contains("deepseek.com") -> "deepseek"
                host.contains("siliconflow") -> "siliconflow"
                host.contains("volces.com") -> "doubao"
                host.contains("generativelanguage.googleapis.com") -> "gemini"
                host.contains("api.openai.com") -> "openai"
                host.contains("api.anthropic.com") -> "anthropic"
                else -> "custom_${(settings.endpoint + "|" + settings.model).hashCode().toUInt().toString(16)}"
            }
        }

        private fun deriveProfileName(settings: ModelSettings): String {
            val host = settings.endpoint.lowercase()
            val model = settings.model.lowercase()
            return when {
                host.contains("bigmodel.cn") -> "智谱 GLM"
                host.contains("dashscope.aliyuncs.com") || host.contains("maas.aliyuncs.com") -> when {
                    model.startsWith("qwen3.8-max") -> "通义 Qwen 3.8 Max"
                    model.startsWith("qwen3.8") -> "通义 Qwen 3.8"
                    model.startsWith("qwen3.7") -> "通义 Qwen 3.7"
                    model.startsWith("deepseek") -> "百炼 DeepSeek"
                    else -> "通义千问"
                }
                host.contains("modelscope.cn") -> "魔搭社区"
                host.contains("deepseek.com") -> "DeepSeek"
                host.contains("siliconflow") -> "硅基流动"
                host.contains("volces.com") -> "火山豆包"
                host.contains("generativelanguage.googleapis.com") -> "Gemini"
                host.contains("api.openai.com") -> "OpenAI"
                host.contains("api.anthropic.com") -> "Claude"
                else -> settings.model.take(24)
            }
        }
    }
}
