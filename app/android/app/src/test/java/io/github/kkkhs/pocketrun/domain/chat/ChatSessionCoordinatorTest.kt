package io.github.kkkhs.pocketrun.domain.chat

import com.anthropic.core.JsonValue
import com.anthropic.models.messages.ContentBlock
import com.anthropic.models.messages.DirectCaller
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlock
import com.anthropic.models.messages.ToolUseBlock
import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.core.preferences.PreferencesStorage
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.memory.MemoryStorage
import io.github.kkkhs.pocketrun.domain.mission.AgentInboxStorage
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.domain.model.ModelCredentialStorage
import io.github.kkkhs.pocketrun.domain.readiness.HostReadinessRepository
import io.github.kkkhs.pocketrun.domain.readiness.LinuxReadinessState
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceStorage
import io.github.kkkhs.pocketrun.engine.control.ControlReadiness
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ConversationCodec
import io.github.kkkhs.pocketrun.taskhost.ConversationRepository
import io.github.kkkhs.pocketrun.taskhost.DeviceInfoTarget
import io.github.kkkhs.pocketrun.taskhost.DisplayAction
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.ExecutionOutcome
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.LinuxTarget
import io.github.kkkhs.pocketrun.taskhost.MemoryCodec
import io.github.kkkhs.pocketrun.taskhost.MemoryNote
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.ModelCredential
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.ModelTransport
import io.github.kkkhs.pocketrun.taskhost.OwnedExecution
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskRepository
import io.github.kkkhs.pocketrun.taskhost.TaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import io.github.kkkhs.pocketrun.taskhost.WorkspaceRootTarget
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChatSessionCoordinatorTest {
    private class MapPrefs : PreferencesStorage {
        private val s = mutableMapOf<String, String>()
        private val b = mutableMapOf<String, Boolean>()
        override fun getString(key: String, defaultValue: String?) = s[key] ?: defaultValue
        override fun putString(key: String, value: String) { s[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = b[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { b[key] = value }
    }

    private class FakeConvStore : ConversationRepository {
        private val items = LinkedHashMap<String, ChatConversation>()
        private var time = 1_000L
        override fun list() = items.values.sortedByDescending { it.updatedAtMillis }
        override fun get(id: String) = items[id]
        override fun create(title: String): ChatConversation {
            val now = ++time
            return ChatConversation(ConversationCodec.newConversationId(), title, now, now, emptyList()).also {
                items[it.id] = it
            }
        }
        override fun appendMessage(conversationId: String, message: ChatMessage, autoTitlePrompt: String?): ChatConversation {
            val cur = checkNotNull(items[conversationId])
            val title = if (autoTitlePrompt != null && cur.messages.isEmpty() && cur.title == "新对话") {
                ConversationCodec.autoTitle(autoTitlePrompt)
            } else {
                cur.title
            }
            return cur.copy(title = title, updatedAtMillis = ++time, messages = cur.messages + message).also {
                items[conversationId] = it
            }
        }
        override fun delete(id: String): List<ChatConversation> {
            items.remove(id)
            return list()
        }
        override fun resetUnreadable(): List<ChatConversation> {
            items.clear()
            return emptyList()
        }
        override fun close() = Unit
    }

    private class FakeModelStorage(var cred: ModelCredential? = ModelCredential(ModelSettings.DEFAULT, "demo-secret-key-1234567890")) :
        ModelCredentialStorage {
        override fun load() = cred
        override fun listProfiles(): List<ModelProfileSummary> =
            cred?.let { listOf(ModelProfileSummary("default", "Default", it.settings, true)) }.orEmpty()
        override fun saveProfile(id: String, name: String, settings: ModelSettings, suppliedKey: String): List<ModelProfileSummary> {
            cred = ModelCredential(settings, suppliedKey)
            return listProfiles()
        }
        override fun activateProfile(id: String) = checkNotNull(cred)
        override fun deleteProfile(id: String): List<ModelProfileSummary> {
            cred = null
            return emptyList()
        }
    }

    private class FakeMemoryStorage : MemoryStorage {
        private var snap = MemoryCodec.snapshot(listOf(MemoryNote(MemoryCodec.newNoteId(), "用户偏好简洁中文回复")))
        override fun snapshot() = snap
        override fun save(expectedRevision: String, id: String, text: String, beforeCommit: () -> Unit): MemorySnapshot {
            beforeCommit()
            val list = snap.notes.toMutableList()
            list += MemoryNote(id.ifEmpty { MemoryCodec.newNoteId() }, text)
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

    private class FakeWorkspaceStorage : WorkspaceStorage {
        val files = linkedMapOf("notes.md" to "hello")
        override fun listFileSummaries() = files.entries.map { it.key to it.value.length.toLong() }
        override fun readFile(relativePath: String): WorkspaceFileContentUi {
            val content = checkNotNull(files[relativePath])
            return WorkspaceFileContentUi(relativePath, content, content.length, "sha")
        }
        override fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi {
            files[relativePath] = content
            return WorkspaceFileContentUi(relativePath, content, content.length, "sha")
        }
        override fun deleteFile(relativePath: String): Boolean = files.remove(relativePath) != null
    }

    private class FakeScheduledRepo : ScheduledTaskRepository {
        override fun list() = emptyList<ScheduledTask>()
        override fun get(id: String): ScheduledTask? = null
        override fun create(title: String, prompt: String, scheduleKind: ScheduleKind, hour: Int, minute: Int, intervalHours: Int, nowMillis: Long) =
            error("unused")
        override fun setEnabled(id: String, enabled: Boolean, nowMillis: Long) = emptyList<ScheduledTask>()
        override fun update(id: String, title: String, prompt: String, scheduleKind: ScheduleKind, hour: Int, minute: Int, intervalHours: Int, nowMillis: Long) =
            error("unused")
        override fun markRunning(id: String, nowMillis: Long) = emptyList<ScheduledTask>()
        override fun recordCompletion(id: String, succeeded: Boolean, summary: String, conversationId: String?, nowMillis: Long) = emptyList<ScheduledTask>()
        override fun delete(id: String) = emptyList<ScheduledTask>()
    }

    private class FakeInboxStorage : AgentInboxStorage {
        val items = mutableListOf<AgentInboxItem>()
        override fun list() = items.toList()
        override fun add(item: AgentInboxItem): List<AgentInboxItem> {
            items.add(0, item)
            return list()
        }
        override fun markStatus(id: String, status: InboxItemStatus) = list()
        override fun markConversationRead(conversationId: String): List<AgentInboxItem> {
            for (i in items.indices) {
                if (items[i].conversationId == conversationId) items[i] = items[i].copy(status = InboxItemStatus.READ)
            }
            return list()
        }
        override fun markAllRead() = list()
        override fun delete(id: String) = list()
        override fun clearDone() = list()
        override fun close() = Unit
    }

    private class ScriptedTransport : ModelTransport {
        data class Req(
            val history: List<MessageParam>,
            private val onDelta: (String) -> Unit,
            private val completion: (Result<Message>) -> Unit,
        ) {
            fun emit(chunk: String) = onDelta(chunk)
            fun reply(msg: Message) = completion(Result.success(msg))
        }

        val queue = LinkedBlockingQueue<Req>()
        override fun request(history: List<MessageParam>, completion: (Result<Message>) -> Unit): Closeable =
            requestStreaming(history, {}, completion)

        override fun requestStreaming(
            history: List<MessageParam>,
            onTextDelta: (String) -> Unit,
            completion: (Result<Message>) -> Unit,
        ): Closeable {
            val req = Req(history, onTextDelta, completion)
            queue += req
            return Closeable {}
        }

        fun next(): Req = checkNotNull(queue.poll(3, TimeUnit.SECONDS)) { "Expected model request" }
        override fun close() = Unit
    }

    private class FakeCapabilities(
        val workspaceRoot: Path,
        val displayTarget: DisplayTarget = DisplayTarget(5L, 42, 1000, true, DisplayEngineKind.VIRTUAL_DISPLAY),
    ) : TaskCapabilities {
        override fun currentDeviceInfoTarget() = DeviceInfoTarget(1000)
        override fun currentLinuxTarget(): LinuxTarget = error("unused")
        override fun currentDisplayTarget() = displayTarget
        override fun currentWorkspaceRoot() = WorkspaceRootTarget(1000, workspaceRoot)
        override fun prepareDeviceInfo(expected: DeviceInfoTarget) = immediate(ToolResult(mapOf("apiLevel" to "36")))
        override fun prepareCountDemoCsv(expected: LinuxTarget, canonicalCsv: Path): OwnedExecution = error("unused")
        override fun prepareDisplay(expected: DisplayTarget, action: DisplayAction) =
            immediate(ToolResult(mapOf("source" to "test", "action" to "tap")))
        override fun prepareWorkspaceWrite(expected: WorkspaceRootTarget, relativePath: String, content: String) =
            immediate(ToolResult(mapOf("path" to relativePath, "status" to "created")))

        private fun immediate(result: ToolResult) = object : OwnedExecution {
            override fun start(completion: (ExecutionOutcome) -> Unit) = completion(ExecutionOutcome.Success(result))
            override fun close() = Unit
        }
    }

    private data class Fixture(
        val workspaceDir: Path,
        val coordinator: ChatSessionCoordinator,
        val transport: ScriptedTransport,
        val prefs: AppPreferencesRepository,
        val missionRepo: MissionRepository,
        val inForeground: MutableStateFlow<Boolean>,
        val deathEvents: MutableSharedFlow<DisplayTarget>,
    ) : Closeable {
        override fun close() {
            coordinator.close()
            missionRepo.close()
            Files.walk(workspaceDir).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun createFixture(): Fixture {
        val workspaceDir = Files.createTempDirectory("pocketrun-chat-coord-").toRealPath()
        val prefs = AppPreferencesRepository(MapPrefs())
        val convStore = FakeConvStore()
        val modelRepo = ModelConfigRepository(FakeModelStorage(), debugBuild = false, ioDispatcher = Dispatchers.Unconfined)
        val memoryRepo = MemoryRepository(FakeMemoryStorage(), ioDispatcher = Dispatchers.Unconfined)
        val wsRepo = WorkspaceRepository(FakeWorkspaceStorage(), ioDispatcher = Dispatchers.Unconfined)
        val inbox = FakeInboxStorage()
        val missionRepo = MissionRepository(FakeScheduledRepo(), inbox, ioDispatcher = Dispatchers.Unconfined)
        val displayTarget = DisplayTarget(5L, 42, 1000, true, DisplayEngineKind.VIRTUAL_DISPLAY)
        val readinessRepo = HostReadinessRepository(
            controlReadinessProvider = {
                ControlReadiness(
                    activeEngine = DisplayEngineKind.VIRTUAL_DISPLAY,
                    activeTarget = displayTarget,
                    virtualDisplayReady = true,
                    virtualDisplayId = 42,
                    virtualDisplayEpoch = 5L,
                    accessibilityReady = false,
                    accessibilityEpoch = null,
                )
            },
            linuxStateProvider = { LinuxReadinessState(ready = true, rootfsGeneration = "gen-1") },
            linuxPreparer = { LinuxReadinessState(ready = true, rootfsGeneration = "gen-1") },
            packageUidProvider = { 1000 },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val inForeground = MutableStateFlow(true)
        val transport = ScriptedTransport()
        val deathEvents = MutableSharedFlow<DisplayTarget>(extraBufferCapacity = 8)
        val coordinator = ChatSessionCoordinator(
            capabilities = FakeCapabilities(workspaceDir, displayTarget),
            conversationStore = convStore,
            modelRepository = modelRepo,
            memoryRepository = memoryRepo,
            workspaceRepository = wsRepo,
            missionRepository = missionRepo,
            readinessRepository = readinessRepo,
            preferences = prefs,
            inForeground = inForeground,
            transportFactory = { _, _ -> transport },
            apiLevelProvider = { 36 },
            ioDispatcher = Dispatchers.Unconfined,
        )
        coordinator.startListeners(deathEvents)
        return Fixture(workspaceDir, coordinator, transport, prefs, missionRepo, inForeground, deathEvents)
    }

    @Test
    fun bootstrapsSendsStreamingTurnRecordsBackgroundInboxAndHandlesConversationCrud() = runBlocking {
        createFixture().use { f ->
            assertFalse(f.coordinator.bootstrapped.value)
            f.coordinator.bootstrap()
            assertTrue(f.coordinator.bootstrapped.value)
            assertNull(f.coordinator.activeConversation.value)

            f.inForeground.value = false
            val started = f.coordinator.sendChatMessage("帮我写个计划", includeMemory = true, activity = null)
            val convId = checkNotNull(started.conversationId)
            val req = f.transport.next()
            assertTrue(req.history.joinToString("\n").contains("用户偏好简洁中文回复"))
            req.emit("好的，")
            req.reply(textMessage("好的，这是你的计划。"))

            await { f.coordinator.chatRuntime.value.phase == ChatPhase.COMPLETED }
            await { f.missionRepo.inboxItems.value.isNotEmpty() }

            assertEquals(1, f.coordinator.conversations.value.size)
            assertEquals(convId, f.coordinator.activeConversation.value?.id)
            assertEquals(InboxItemKind.BRIEFING, f.missionRepo.inboxItems.value.single().kind)
            assertEquals(InboxItemStatus.UNREAD, f.missionRepo.inboxItems.value.single().status)

            // Selecting conversation marks its inbox items read
            f.coordinator.selectConversation(convId)
            assertEquals(InboxItemStatus.READ, f.missionRepo.inboxItems.value.single().status)

            // Creating new conversation clears active selection; deleting removes conversation
            f.coordinator.createNewConversation()
            assertNull(f.coordinator.activeConversation.value)
            f.coordinator.deleteConversation(convId)
            assertTrue(f.coordinator.conversations.value.isEmpty())
        }
    }

    @Test
    fun approvesPendingToolAndInvalidatesOnDisplayDeathEvent() = runBlocking {
        createFixture().use { f ->
            f.coordinator.bootstrap()
            f.coordinator.setApprovalMode(ChatApprovalMode.ASK_SENSITIVE)

            f.coordinator.sendChatMessage("点一下屏幕", includeMemory = false, activity = null)
            val r1 = f.transport.next()
            r1.reply(
                toolUseMessage(
                    toolCall(
                        "call_1",
                        "app_tap",
                        mapOf("x" to 100, "y" to 200),
                    ),
                ),
            )
            await { f.coordinator.chatRuntime.value.phase == ChatPhase.WAITING_APPROVAL }
            val nonce = checkNotNull(f.coordinator.chatRuntime.value.pendingApproval?.requestNonce)

            // Emitting matching display death invalidates pending approval via controlRouter.deathEvents!
            f.deathEvents.tryEmit(DisplayTarget(5L, 42, 1000, true, DisplayEngineKind.VIRTUAL_DISPLAY))
            await { f.coordinator.chatRuntime.value.phase == ChatPhase.FAILED }

            val expiredError = runCatching { f.coordinator.decideApproval(nonce, approve = true) }.exceptionOrNull()
            assertNotNull(expiredError)

            // Next turn: approve workspace_write_file explicitly via decideApproval
            f.coordinator.createNewConversation()
            f.coordinator.sendChatMessage("写文件", includeMemory = false, activity = null)
            val r2 = f.transport.next()
            r2.reply(
                toolUseMessage(
                    toolCall(
                        "call_2",
                        "workspace_write_file",
                        mapOf("path" to "todo.md", "content" to "done"),
                    ),
                ),
            )
            await { f.coordinator.chatRuntime.value.phase == ChatPhase.WAITING_APPROVAL }
            val writeNonce = checkNotNull(f.coordinator.chatRuntime.value.pendingApproval?.requestNonce)
            assertTrue(f.coordinator.decideApproval(writeNonce, approve = true))

            val r3 = f.transport.next()
            r3.reply(textMessage("文件已保存。"))
            await { f.coordinator.chatRuntime.value.phase == ChatPhase.COMPLETED }
        }
    }

    @Test
    fun errorFormatterMapsKnownErrorCodesToFriendlyChineseMessages() {
        assertTrue(
            ChatErrorFormatter.friendlyChatError(IllegalStateException("MODEL_CREDENTIAL_REQUIRED"))
                .contains("API Key"),
        )
        assertTrue(
            ChatErrorFormatter.friendlyChatError(IllegalStateException("INVALID_CHAT_PROMPT"))
                .contains("2048"),
        )
        assertTrue(
            ChatErrorFormatter.friendlyModelError(IllegalArgumentException("MODEL_PROFILE_LIMIT"))
                .contains("8"),
        )
        assertEquals(
            "请使用 HTTPS 接口地址。",
            ChatErrorFormatter.friendlyModelError(
                IllegalArgumentException(
                    "Use HTTPS, or the fixed loopback gateway in a debug build; credentials, query and fragment are forbidden.",
                ),
            ),
        )
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
        while (!condition()) {
            if (System.nanoTime() >= deadline) fail("Timed out waiting for condition")
            Thread.sleep(15)
        }
    }

    private fun textMessage(text: String): Message = buildMessage(
        StopReason.END_TURN,
        listOf(ContentBlock.ofText(TextBlock.builder().citations(emptyList()).text(text).build())),
    )

    private fun toolUseMessage(vararg blocks: ContentBlock): Message =
        buildMessage(StopReason.TOOL_USE, blocks.toList())

    private fun buildMessage(reason: StopReason, blocks: List<ContentBlock>): Message =
        JsonValue.from(
            mapOf(
                "id" to "msg_${System.nanoTime()}",
                "type" to "message",
                "role" to "assistant",
                "model" to "claude-opus-5-5",
                "content" to blocks,
                "stop_reason" to reason.asString(),
                "stop_sequence" to null,
                "usage" to mapOf("input_tokens" to 10L, "output_tokens" to 12L),
            ),
        ).convert(Message::class.java)!!

    private fun toolCall(id: String, name: String, input: Map<String, Any>): ContentBlock =
        ContentBlock.ofToolUse(
            ToolUseBlock.builder()
                .id(id)
                .name(name)
                .caller(DirectCaller.builder().build())
                .input(JsonValue.from(input))
                .build(),
        )
}
