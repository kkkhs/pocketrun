package io.github.kkkhs.pocketrun.domain.model

import com.anthropic.core.JsonValue
import com.anthropic.models.messages.ContentBlock
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlock
import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.core.preferences.PreferencesStorage
import io.github.kkkhs.pocketrun.domain.chat.BuildDefaultModelSeeder
import io.github.kkkhs.pocketrun.domain.chat.DefaultModelSeedConfig
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.memory.MemoryStorage
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceStorage
import io.github.kkkhs.pocketrun.taskhost.MemoryCodec
import io.github.kkkhs.pocketrun.taskhost.MemoryNote
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ModelTransport
import java.io.Closeable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelConfigRepositoryTest {
    private class MapPrefs : PreferencesStorage {
        val strings = mutableMapOf<String, String>()
        val booleans = mutableMapOf<String, Boolean>()
        override fun getString(key: String, defaultValue: String?) = strings[key] ?: defaultValue
        override fun putString(key: String, value: String) { strings[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = booleans[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    }

    private class InMemoryModelStorage : ModelCredentialStorage {
        data class Entry(val id: String, val name: String, val settings: ModelSettings, val key: String)

        private val entries = mutableListOf<Entry>()
        private var activeId: String? = null

        override fun load(): ModelCredential? {
            val active = entries.firstOrNull { it.id == activeId } ?: entries.firstOrNull() ?: return null
            return ModelCredential(active.settings, active.key)
        }

        override fun listProfiles(): List<ModelProfileSummary> = entries.map {
            ModelProfileSummary(it.id, it.name, it.settings, it.id == activeId)
        }

        override fun saveProfile(
            id: String,
            name: String,
            settings: ModelSettings,
            suppliedKey: String,
        ): List<ModelProfileSummary> {
            val effectiveId = id.ifEmpty { "p_${entries.size + 1}" }
            val effectiveName = name.ifEmpty { settings.model }
            ModelSettings.validateCredential(suppliedKey)
            entries.removeAll { it.id == effectiveId }
            entries += Entry(effectiveId, effectiveName, settings, suppliedKey)
            activeId = effectiveId
            return listProfiles()
        }

        override fun activateProfile(id: String): ModelCredential {
            val target = entries.firstOrNull { it.id == id } ?: throw IllegalArgumentException("MODEL_PROFILE_NOT_FOUND")
            activeId = target.id
            return ModelCredential(target.settings, target.key)
        }

        override fun deleteProfile(id: String): List<ModelProfileSummary> {
            entries.removeAll { it.id == id }
            if (activeId == id) activeId = entries.firstOrNull()?.id
            return listProfiles()
        }
    }

    private class InMemoryMemoryStorage : MemoryStorage {
        private var snap = MemoryCodec.snapshot(emptyList())
        override fun snapshot() = snap
        override fun save(expectedRevision: String, id: String, text: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            val list = snap.notes.toMutableList()
            if (id.isEmpty()) {
                list += MemoryNote(MemoryCodec.newNoteId(), text)
            } else {
                val idx = list.indexOfFirst { it.id == id }
                list[idx] = MemoryNote(id, text)
            }
            snap = MemoryCodec.snapshot(list)
            return snap
        }
        override fun delete(expectedRevision: String, id: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            snap = MemoryCodec.snapshot(snap.notes.filterNot { it.id == id })
            return snap
        }
        override fun clear(expectedRevision: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            snap = MemoryCodec.snapshot(emptyList())
            return snap
        }
        override fun close() = Unit
    }

    private class InMemoryWorkspaceStorage : WorkspaceStorage {
        val map = linkedMapOf<String, String>()
        override fun listFileSummaries() = map.entries.map { it.key to it.value.toByteArray().size.toLong() }
        override fun readFile(relativePath: String): WorkspaceFileContentUi {
            val c = checkNotNull(map[relativePath])
            return WorkspaceFileContentUi(relativePath, c, c.toByteArray().size, "sha")
        }
        override fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi {
            map[relativePath] = content
            return WorkspaceFileContentUi(relativePath, content, content.toByteArray().size, "sha")
        }
        override fun deleteFile(relativePath: String) = map.remove(relativePath) != null
    }

    @Test
    fun seedsDefaultProfileHandlesCrudAndRespectsUserClearedFlag() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val seedPrefs = MapPrefs()
        val storage = InMemoryModelStorage()
        var mutations = 0
        val seeder = BuildDefaultModelSeeder(
            seedStorage = seedPrefs,
            modelStorage = storage,
            config = DefaultModelSeedConfig(
                endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
                model = "qwen3.8-flash",
                apiKey = "sk-test-default-model-key-123456",
                protocol = "openai",
                debugBuild = true,
            ),
        )
        val repo = ModelConfigRepository(
            storage = storage,
            debugBuild = false,
            seeder = seeder,
            onBeforeConfigMutation = { mutations++ },
            ioDispatcher = dispatcher,
        )

        assertTrue(repo.seedIfNeeded())
        // Qwen flash automatically seeds companion qwen_max + primary profile.
        assertEquals(2, repo.modelProfiles.value.size)
        assertEquals("qwen3.8-flash", repo.modelConfig.value.model)
        assertTrue(repo.modelConfig.value.hasCredential)

        // Second seed is a no-op because signature matches.
        assertFalse(repo.seedIfNeeded())

        // Activate companion profile & save custom profile.
        repo.activateProfile("qwen_max")
        assertEquals("qwen3.8-max", repo.modelConfig.value.model)
        assertEquals(1, mutations)

        // Release debugBuild=false rejects http://127.0.0.1:8790 with friendly error.
        val err = runCatching {
            repo.saveProfile("local", "Local", "http://127.0.0.1:8790", "demo", "sk-1234567890abcdef", "openai")
        }.exceptionOrNull()
        assertEquals("请使用 HTTPS 接口地址。", err?.message)

        // Deleting all profiles sets user_cleared_model=true so seeder does not re-seed.
        repo.modelProfiles.value.map { it.id }.forEach { repo.deleteProfile(it) }
        assertFalse(repo.modelConfig.value.hasCredential)
        assertFalse(repo.seedIfNeeded())
    }

    @Test
    fun testsConnectionLatencyAndHandlesTransportSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryModelStorage()
        var clock = 1_000L
        val repo = ModelConfigRepository(
            storage = storage,
            debugBuild = false,
            nowMillis = { clock },
            transportFactory = { _, _ ->
                object : ModelTransport {
                    override fun request(history: List<MessageParam>, completion: (Result<Message>) -> Unit) = Closeable {}
                    override fun requestStreaming(
                        history: List<MessageParam>,
                        onTextDelta: (String) -> Unit,
                        completion: (Result<Message>) -> Unit,
                    ): Closeable {
                        clock += 42L
                        val msg = JsonValue.from(
                            mapOf(
                                "id" to "msg_ok",
                                "type" to "message",
                                "role" to "assistant",
                                "model" to "qwen3.8-flash",
                                "content" to listOf(
                                    ContentBlock.ofText(TextBlock.builder().citations(emptyList()).text("OK").build()),
                                ),
                                "stop_reason" to StopReason.END_TURN.asString(),
                                "stop_sequence" to null,
                                "usage" to mapOf("input_tokens" to 2L, "output_tokens" to 1L),
                            ),
                        ).convert(Message::class.java)!!
                        completion(Result.success(msg))
                        return Closeable {}
                    }
                    override fun close() = Unit
                }
            },
            ioDispatcher = dispatcher,
        )

        val elapsed = repo.testConnection(
            endpoint = "https://api.openai.com/v1",
            model = "gpt-4o-mini",
            apiKey = "sk-valid-test-credential-123456",
            protocol = ModelProtocol.OPENAI.wireName,
        )
        assertEquals(42L, elapsed)
    }

    @Test
    fun memoryAndWorkspaceRepositoriesPerformPureJvmCrudAndValidation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var memoryCancels = 0
        val memoryRepo = MemoryRepository(
            storage = InMemoryMemoryStorage(),
            onBeforeMemoryMutation = { memoryCancels++ },
            ioDispatcher = dispatcher,
        )
        memoryRepo.saveNote("", "喜欢纯黑主题")
        assertEquals(1, memoryRepo.memory.value.notes.size)
        assertEquals(1, memoryCancels)

        // Agent remember deduplicates case-insensitively and saves new notes.
        assertEquals("already_saved" to 1, memoryRepo.rememberFromAgent("  喜欢纯黑主题  "))
        assertEquals("saved" to 2, memoryRepo.rememberFromAgent("默认使用人民币计价"))
        assertEquals(2, memoryRepo.memory.value.notes.size)
        memoryRepo.clear()
        assertTrue(memoryRepo.memory.value.notes.isEmpty())
        memoryRepo.close()

        val wsRepo = WorkspaceRepository(InMemoryWorkspaceStorage(), ioDispatcher = dispatcher)
        val imported = wsRepo.importTextBytes("../../周报 草稿.txt", "内容正文".toByteArray(Charsets.UTF_8))
        assertEquals("周报_草稿.txt", imported.path)
        assertEquals(1, wsRepo.workspaceFiles.value.size)
        assertEquals("周报_草稿.txt", wsRepo.summaryForPrompt())

        val binaryErr = runCatching { wsRepo.importTextBytes("binary.bin", byteArrayOf(1, 0, 2)) }.exceptionOrNull()
        assertTrue(binaryErr is IllegalStateException)
        wsRepo.deleteFile(imported.path)
        assertTrue(wsRepo.workspaceFiles.value.isEmpty())
    }
}
