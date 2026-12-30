package io.github.kkkhs.pocketrun.domain.model

import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageParam
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.domain.chat.BuildDefaultModelSeeder
import io.github.kkkhs.pocketrun.domain.chat.ChatErrorFormatter
import io.github.kkkhs.pocketrun.taskhost.ChatEngine
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelCredentialStore
import io.github.kkkhs.pocketrun.taskhost.ModelMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ModelTransport
import io.github.kkkhs.pocketrun.taskhost.ModelTransports
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Narrow credential/profile persistence contract for pure-JVM testing of [ModelConfigRepository]. */
internal interface ModelCredentialStorage {
    fun load(): ModelCredential?
    fun listProfiles(): List<ModelProfileSummary>
    fun saveProfile(
        id: String,
        name: String,
        settings: ModelSettings,
        suppliedKey: String,
    ): List<ModelProfileSummary>
    fun activateProfile(id: String): ModelCredential
    fun deleteProfile(id: String): List<ModelProfileSummary>
}

internal class AndroidModelCredentialStorage(
    private val store: ModelCredentialStore,
) : ModelCredentialStorage {
    override fun load(): ModelCredential? = store.load()
    override fun listProfiles(): List<ModelProfileSummary> = store.listProfiles()
    override fun saveProfile(
        id: String,
        name: String,
        settings: ModelSettings,
        suppliedKey: String,
    ): List<ModelProfileSummary> = store.saveProfile(id, name, settings, suppliedKey)
    override fun activateProfile(id: String): ModelCredential = store.activateProfile(id)
    override fun deleteProfile(id: String): List<ModelProfileSummary> = store.deleteProfile(id)
}

/**
 * Domain repository owning model configuration profiles, active selection, debug seeding,
 * and streaming connection checks.
 */
internal class ModelConfigRepository(
    private val storage: ModelCredentialStorage,
    private val debugBuild: Boolean,
    private val seeder: BuildDefaultModelSeeder? = null,
    private val onBeforeConfigMutation: () -> Unit = {},
    private val transportFactory: (ModelCredential, ModelMode) -> ModelTransport = ModelTransports::create,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    private val _modelConfig = MutableStateFlow(ModelConfigUi())
    val modelConfig: StateFlow<ModelConfigUi> = _modelConfig.asStateFlow()

    private val _modelProfiles = MutableStateFlow<List<ModelProfileSummary>>(emptyList())
    val modelProfiles: StateFlow<List<ModelProfileSummary>> = _modelProfiles.asStateFlow()

    suspend fun seedIfNeeded(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val seeded = seeder?.seedIfNeeded() == true
            if (seeded) refreshLocked()
            seeded
        }
    }

    suspend fun refresh(): ModelConfigUi = withContext(ioDispatcher) {
        mutex.withLock { refreshLocked() }
    }

    fun loadActiveCredential(): ModelCredential? {
        seeder?.seedIfNeeded()
        return storage.load()
    }

    suspend fun saveProfile(
        id: String,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
    ) = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                onBeforeConfigMutation()
                val settings = ModelSettings(
                    endpoint = endpoint.trim(),
                    model = model.trim(),
                    protocol = ModelProtocol.fromWireName(protocol),
                    debugBuild = debugBuild,
                )
                storage.saveProfile(id, name.trim(), settings, apiKey.trim())
                seeder?.markUserCleared(false)
                refreshLocked()
            } catch (error: Exception) {
                throw IllegalStateException(ChatErrorFormatter.friendlyModelError(error))
            }
        }
    }

    suspend fun activateProfile(id: String) = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                onBeforeConfigMutation()
                storage.activateProfile(id)
                seeder?.markUserCleared(false)
                refreshLocked()
            } catch (error: Exception) {
                throw IllegalStateException(ChatErrorFormatter.friendlyModelError(error))
            }
        }
    }

    suspend fun deleteProfile(id: String) = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                onBeforeConfigMutation()
                val remaining = storage.deleteProfile(id)
                if (remaining.isEmpty()) {
                    seeder?.markUserCleared(true)
                }
                refreshLocked()
            } catch (error: Exception) {
                throw IllegalStateException(ChatErrorFormatter.friendlyModelError(error))
            }
        }
    }

    suspend fun testConnection(
        endpoint: String,
        model: String,
        apiKey: String,
        protocol: String,
        timeoutMillis: Long = CONNECTION_TEST_TIMEOUT_MS,
    ): Long {
        val credential = withContext(ioDispatcher) {
            mutex.withLock {
                try {
                    val effectiveKey = apiKey.trim().ifEmpty {
                        storage.load()?.apiKey ?: throw IllegalStateException("MODEL_CREDENTIAL_REQUIRED")
                    }
                    val settings = ModelSettings(
                        endpoint = endpoint.trim(),
                        model = model.trim(),
                        protocol = ModelProtocol.fromWireName(protocol),
                        debugBuild = debugBuild,
                    )
                    ModelSettings.validateCredential(effectiveKey)
                    ModelCredential(settings, effectiveKey)
                } catch (error: Exception) {
                    throw IllegalStateException(ChatErrorFormatter.friendlyModelError(error))
                }
            }
        }
        val started = nowMillis()
        val transport = transportFactory(credential, ModelMode.CHAT)
        val resultDeferred = CompletableDeferred<Result<Message>>()
        val pending = transport.requestStreaming(
            history = listOf(MessageParam.ofUser("Reply OK")),
            onTextDelta = {},
        ) { res ->
            resultDeferred.complete(res)
        }
        return try {
            val outcome = withTimeoutOrNull(timeoutMillis) { resultDeferred.await() }
            if (outcome == null) {
                pending.close()
                throw IllegalStateException("连接超时（18s），请检查网络或接口地址。")
            }
            outcome.getOrElse { err ->
                throw IllegalStateException(ChatEngine.friendlyTransportError(err))
            }
            (nowMillis() - started).coerceAtLeast(1L)
        } finally {
            runCatching { pending.close() }
            runCatching { transport.close() }
        }
    }

    private fun refreshLocked(): ModelConfigUi {
        val saved = runCatching { storage.load() }.getOrNull()
        val settings = saved?.settings ?: ModelSettings.DEFAULT
        val ui = ModelConfigUi(
            endpoint = settings.endpoint,
            model = settings.model,
            hasCredential = saved != null,
            protocol = settings.protocol.wireName,
        )
        _modelConfig.value = ui
        _modelProfiles.value = runCatching { storage.listProfiles() }.getOrDefault(emptyList())
        return ui
    }

    companion object {
        private const val CONNECTION_TEST_TIMEOUT_MS = 18_000L
    }
}
