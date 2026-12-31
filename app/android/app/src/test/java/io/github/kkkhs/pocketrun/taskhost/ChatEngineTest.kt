package io.github.kkkhs.pocketrun.taskhost

import com.anthropic.core.JsonValue
import com.anthropic.models.messages.ContentBlock
import com.anthropic.models.messages.DirectCaller
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlock
import com.anthropic.models.messages.ToolUseBlock
import io.github.kkkhs.pocketrun.WorkspaceSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ChatEngineTest {
    private val filesDir = Files.createTempDirectory("pocketrun-chat-engine-").toRealPath()
    private val workspaceSession = WorkspaceSession(filesDir.toFile()).also { it.prepare() }
    @Volatile private var now = 0L
    private val clock = MonotonicClock { now }
    private val store = InMemoryConversationRepository()
    private val capabilities = RealWorkspaceCapabilities(workspaceSession)
    private val host = TaskHost(capabilities, clock, NonceSource { "abcdefghijklmnop" })
    private val task = SingleTaskContext(host, clock)
    private val engine = ChatEngine(
        task,
        store,
        clock,
        approveByPolicy = { nonce -> host.onAppUiDecision(nonce, AppUiDecision.APPROVE) },
    )

    @After
    fun tearDown() {
        engine.close()
        task.close()
        workspaceSession.close()
        Files.walk(filesDir).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
    }

    @Test
    fun streamsTextAndPreservesMultiTurnConversationHistory() {
        val firstTransport = StreamingScriptedTransport()
        val started = engine.send(null, "你好，介绍一下你自己", firstTransport, "workspaceReady=true")
        val convId = checkNotNull(started.conversationId)
        val req1 = firstTransport.next()
        req1.emitDelta("你好！我是 ")
        req1.emitDelta("PocketRun。")
        await { engine.state().streamingText == "你好！我是 PocketRun。" }
        req1.reply(textMessage("你好！我是 PocketRun。", tokens = 12))
        await { engine.state().phase == ChatPhase.COMPLETED }

        val savedAfterFirst = checkNotNull(store.get(convId))
        assertEquals(2, savedAfterFirst.messages.size)
        assertEquals("你好，介绍一下你自己", savedAfterFirst.title)
        assertEquals("你好！我是 PocketRun。", savedAfterFirst.messages[1].text)
        assertEquals(12L, savedAfterFirst.messages[1].outputTokens)

        val secondTransport = StreamingScriptedTransport()
        engine.send(convId, "我上一句说了什么？", secondTransport, "workspaceReady=true")
        val req2 = secondTransport.next()
        val joinedHistory = req2.history.joinToString("\n")
        assertTrue(joinedHistory.contains("你好，介绍一下你自己"))
        assertTrue(joinedHistory.contains("你好！我是 PocketRun。"))
        assertTrue(joinedHistory.contains("我上一句说了什么？"))
        req2.reply(textMessage("你刚才让我介绍一下自己。", tokens = 10))
        await { engine.state().phase == ChatPhase.COMPLETED }
        assertEquals(4, checkNotNull(store.get(convId)).messages.size)
    }

    @Test
    fun executesAutoListAndPhoneApprovedWorkspaceWriteEndToEnd() {
        val transport = StreamingScriptedTransport()
        val started = engine.send(null, "列出文件并写 summary.md", transport, "workspaceReady=true")
        val convId = checkNotNull(started.conversationId)

        val round1 = transport.next()
        round1.reply(toolUseMessage(
            toolCall("t1", "workspace_list_files", emptyMap()),
            toolCall("t2", "workspace_write_file", mapOf("path" to "reports/summary.md", "content" to "# 汇总\n共 2 条记录\n")),
        ))

        // workspace_list_files auto-runs; workspace_write_file must pause for phone approval!
        await { engine.state().phase == ChatPhase.WAITING_APPROVAL }
        val waiting = engine.state()
        assertNotNull(waiting.pendingApproval)
        assertEquals("workspace.write_file", waiting.pendingApproval!!.tool)
        assertEquals(1, waiting.activeTools.size)
        assertEquals("workspace.list_files", waiting.activeTools[0].tool)
        assertFalse(Files.exists(workspaceSession.ensureRoot().toPath().resolve("reports/summary.md")))

        assertTrue(host.onAppUiDecision(waiting.pendingApproval!!.requestNonce, AppUiDecision.APPROVE))

        val round2 = transport.next()
        val serialized = round2.history.joinToString("\n")
        assertTrue(serialized.contains("items.csv"))
        assertTrue(serialized.contains("path=reports/summary.md"))
        assertTrue(serialized.contains("status=created"))

        round2.reply(textMessage("已为你创建 reports/summary.md。", tokens = 18))
        await { engine.state().phase == ChatPhase.COMPLETED }

        val onDisk = workspaceSession.readTextFile("reports/summary.md")
        assertEquals("# 汇总\n共 2 条记录\n", onDisk.content)
        val assistantMsg = checkNotNull(store.get(convId)).messages.last()
        assertEquals(2, assistantMsg.tools.size)
        assertEquals("workspace.write_file", assistantMsg.tools[1].tool)
    }

    @Test
    fun rejectingWorkspaceReadCancelsTurnWithoutDisclosingFile() {
        val transport = StreamingScriptedTransport()
        val started = engine.send(null, "读取 items.csv", transport, "workspaceReady=true")
        val convId = checkNotNull(started.conversationId)

        transport.next().reply(toolUseMessage(
            toolCall("r1", "workspace_read_file", mapOf("path" to "items.csv")),
        ))
        await { engine.state().phase == ChatPhase.WAITING_APPROVAL }
        val nonce = engine.state().pendingApproval!!.requestNonce
        assertTrue(host.onAppUiDecision(nonce, AppUiDecision.REJECT))
        await { engine.state().phase == ChatPhase.CANCELLED }

        assertTrue(transport.requests.isEmpty())
        val lastMsg = checkNotNull(store.get(convId)).messages.last()
        assertEquals("assistant", lastMsg.role)
        assertTrue(lastMsg.text.contains("拒绝"))
    }

    @Test
    fun orphanedFailedUserPromptIsReplacedByLaterUserPromptInHistory() {
        val conv = store.create("测试会话")
        // Simulate an earlier failed turn that persisted a user prompt without an assistant reply,
        // followed by a real user/assistant turn.
        store.appendMessage(conv.id, ChatMessage("m1", "user", "用 PRoot Linux 查看 /etc/alpine-release", 10L))
        store.appendMessage(conv.id, ChatMessage("m2", "user", "你好", 20L))
        store.appendMessage(conv.id, ChatMessage("m3", "assistant", "你好，需要我帮你做什么？", 30L))

        val transport = StreamingScriptedTransport()
        engine.send(conv.id, "你会干啥", transport, "workspaceReady=true")
        val call = transport.next()
        call.reply(textMessage("我可以帮你处理文件、运行 Linux 命令和操控应用。"))
        await { engine.state().phase == ChatPhase.COMPLETED }

        assertEquals(3, call.history.size)
        val firstText = call.history[0].content().asString()
        assertEquals("你好", firstText)
        assertTrue("Stale failed prompt leaked into history: $firstText", !firstText.contains("alpine-release"))
        assertEquals("你好，需要我帮你做什么？", call.history[1].content().asString())
        assertTrue(call.history[2].content().asString().startsWith("你会干啥"))
    }

    @Test
    fun turboModeAutoApprovesMultiStepWorkspaceReadAndWriteWithoutPausing() {
        engine.setApprovalMode(ChatApprovalMode.TURBO)
        val transport = StreamingScriptedTransport()
        val started = engine.send(null, "读取 items.csv 并写入 summary.md", transport, "workspaceReady=true")
        val convId = checkNotNull(started.conversationId)

        transport.next().reply(toolUseMessage(
            toolCall("t1", "workspace_read_file", mapOf("path" to "items.csv")),
            toolCall("t2", "workspace_write_file", mapOf("path" to "summary.md", "content" to "# Summary\nOK\n")),
        ))
        // In TURBO mode both tools auto-execute without ever waiting for phone UI approval.
        val finalCall = transport.next()
        finalCall.reply(textMessage("已自动完成读取与写入。"))
        await { engine.state().phase == ChatPhase.COMPLETED }

        val saved = checkNotNull(store.get(convId)).messages.last()
        assertEquals(2, saved.tools.size)
        assertEquals("workspace.read_file", saved.tools[0].tool)
        assertEquals("workspace.write_file", saved.tools[1].tool)
        assertEquals("# Summary\nOK\n", workspaceSession.readTextFile("summary.md").content)
    }

    @Test
    fun autoSafeModeAutoApprovesReadButAsksBeforeWrite() {
        engine.setApprovalMode(ChatApprovalMode.AUTO_SAFE)
        val transport = StreamingScriptedTransport()
        engine.send(null, "读取 items.csv 再写入 note.md", transport, "workspaceReady=true")

        transport.next().reply(toolUseMessage(
            toolCall("r1", "workspace_read_file", mapOf("path" to "items.csv")),
            toolCall("w1", "workspace_write_file", mapOf("path" to "note.md", "content" to "hello")),
        ))
        // Read auto-approves; write pauses for phone approval.
        await { engine.state().phase == ChatPhase.WAITING_APPROVAL }
        assertEquals("workspace.write_file", engine.state().pendingApproval?.tool)

        // Switching to TURBO mid-turn immediately unblocks the waiting write step.
        engine.setApprovalMode(ChatApprovalMode.TURBO)
        transport.next().reply(textMessage("写入完成。"))
        await { engine.state().phase == ChatPhase.COMPLETED }
        assertEquals("hello", workspaceSession.readTextFile("note.md").content)
    }

    @Test
    fun truncatedMaxTokensTextReplyIsPreservedInsteadOfDiscarded() {
        val transport = StreamingScriptedTransport()
        val started = engine.send(null, "写一篇超长分析", transport, "workspaceReady=true")
        val convId = checkNotNull(started.conversationId)

        transport.next().reply(
            buildMessage(
                StopReason.MAX_TOKENS,
                listOf(ContentBlock.ofText(TextBlock.builder().citations(emptyList()).text("这是很长的前半段回答").build())),
                4096L,
            ),
        )
        await { engine.state().phase == ChatPhase.COMPLETED }

        val reply = checkNotNull(store.get(convId)).messages.last().text
        assertTrue(reply.startsWith("这是很长的前半段回答"))
        assertTrue(reply.contains("继续"))
    }

    @Test
    fun retryingFailedTailUserPromptDoesNotDuplicateUserBubble() {
        val conv = store.create("重试测试")
        store.appendMessage(
            conv.id,
            ChatMessage(id = ConversationCodec.newMessageId(), role = "user", text = "帮我总结一下", timestampMillis = 100L),
        )
        val transport = StreamingScriptedTransport()
        engine.send(conv.id, "帮我总结一下", transport, "workspaceFiles=[items.csv]")
        val call = transport.next()
        assertEquals(1, call.history.size)
        call.reply(textMessage("总结完成"))
        await { engine.state().phase == ChatPhase.COMPLETED }

        val messages = checkNotNull(store.get(conv.id)).messages
        assertEquals(listOf("user", "assistant"), messages.map { it.role })
        assertEquals("帮我总结一下", messages[0].text)
        assertEquals("总结完成", messages[1].text)
    }

    @Test
    fun priorAssistantToolTracesAreIncludedInFollowUpHistory() {
        val conv = store.create("应用商店")
        store.appendMessage(
            conv.id,
            ChatMessage(id = ConversationCodec.newMessageId(), role = "user", text = "打开QQ", timestampMillis = 100L),
        )
        store.appendMessage(
            conv.id,
            ChatMessage(
                id = ConversationCodec.newMessageId(),
                role = "assistant",
                text = "手机上没有安装QQ，要去应用商店下载吗？",
                timestampMillis = 200L,
                tools = listOf(ChatToolTrace("app.list_apps", "succeeded", "查「QQ」命中 1 个（腾讯视频）")),
            ),
        )
        val transport = StreamingScriptedTransport()
        engine.send(conv.id, "可以", transport, "displayReady=true; appStore=应用商店 (com.bbk.appstore); approvalMode=turbo")
        val call = transport.next()
        val historyText = call.history.joinToString("\n") { it.content().toString() }
        assertTrue(historyText.contains("app.list_apps"))
        assertTrue(historyText.contains("查「QQ」命中 1 个"))
        assertTrue(historyText.contains("com.bbk.appstore"))
        call.reply(textMessage("正在打开应用商店搜索QQ。"))
        await { engine.state().phase == ChatPhase.COMPLETED }
    }

    @Test
    fun lifecycleCallbackEmitsPhaseTransitionsForForegroundKeepAlive() {
        val phases = mutableListOf<ChatPhase>()
        val trackedEngine = ChatEngine(
            task,
            store,
            clock,
            approveByPolicy = { nonce -> host.onAppUiDecision(nonce, AppUiDecision.APPROVE) },
            onLifecycleChange = { phase, _, _ ->
                synchronized(phases) { phases += phase }
            },
        )
        try {
            val transport = StreamingScriptedTransport()
            trackedEngine.send(null, "帮我看一下工作区文件", transport, "workspaceReady=true")
            val call1 = transport.next()
            call1.reply(toolUseMessage(toolCall("t1", "workspace_write_file", mapOf("path" to "lifecycle.md", "content" to "ok"))))
            val approvalDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (trackedEngine.state().phase != ChatPhase.WAITING_APPROVAL) {
                if (System.nanoTime() >= approvalDeadline) {
                    fail("Timed out waiting for WAITING_APPROVAL; state=${trackedEngine.state()}")
                }
                Thread.sleep(15)
            }
            val nonce = checkNotNull(trackedEngine.state().pendingApproval?.requestNonce)
            host.onAppUiDecision(nonce, AppUiDecision.APPROVE)
            val call2 = transport.next()
            call2.reply(textMessage("工作区已查看完毕。"))
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (trackedEngine.state().phase != ChatPhase.COMPLETED) {
                if (System.nanoTime() >= end) fail("Timed out waiting for trackedEngine completion")
                Thread.sleep(15)
            }
            val recorded = synchronized(phases) { phases.toList() }
            assertTrue("Expected STREAMING in $recorded", recorded.contains(ChatPhase.STREAMING))
            assertTrue("Expected WAITING_APPROVAL in $recorded", recorded.contains(ChatPhase.WAITING_APPROVAL))
            assertTrue("Expected TOOL_EXECUTING in $recorded", recorded.contains(ChatPhase.TOOL_EXECUTING))
            assertEquals(ChatPhase.COMPLETED, recorded.last())
        } finally {
            trackedEngine.close()
        }
    }

    @Test
    fun workspacePathTraversalIsRejectedAtTargetValidation() {
        val root = workspaceSession.ensureRoot().toPath()
        for (bad in listOf("../secret.txt", "/etc/hosts", "./items.csv", ".pocketrun-temp.tmp", "a/b/c/d/e.txt")) {
            try {
                CanonicalChildPath.targetRegularFile(root, bad)
                fail("Expected rejection for $bad")
            } catch (_: ToolValidationException) {
                // expected
            }
        }
    }

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
        while (!condition()) {
            if (System.nanoTime() >= end) fail("Timed out waiting; state=${engine.state()}")
            Thread.sleep(15)
        }
    }

    private fun textMessage(text: String, tokens: Long = 8L): Message =
        buildMessage(
            StopReason.END_TURN,
            listOf(ContentBlock.ofText(TextBlock.builder().citations(emptyList()).text(text).build())),
            tokens,
        )

    private fun toolUseMessage(vararg blocks: ContentBlock): Message =
        buildMessage(StopReason.TOOL_USE, blocks.toList(), 15L)

    private fun buildMessage(reason: StopReason, blocks: List<ContentBlock>, tokens: Long): Message =
        JsonValue.from(
            mapOf(
                "id" to "msg_test_${System.nanoTime()}",
                "type" to "message",
                "role" to "assistant",
                "model" to "claude-opus-5-5",
                "content" to blocks,
                "stop_reason" to reason.asString(),
                "stop_sequence" to null,
                "usage" to mapOf("input_tokens" to 10L, "output_tokens" to tokens),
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

    private class StreamingScriptedTransport : ModelTransport {
        data class Call(
            val history: List<MessageParam>,
            private val onDelta: (String) -> Unit,
            private val completion: (Result<Message>) -> Unit,
        ) {
            @Volatile var cancelled = false
            fun emitDelta(chunk: String) { if (!cancelled) onDelta(chunk) }
            fun reply(message: Message) = completion(Result.success(message))
        }

        val requests = LinkedBlockingQueue<Call>()

        override fun request(history: List<MessageParam>, completion: (Result<Message>) -> Unit): Closeable =
            requestStreaming(history, {}, completion)

        override fun requestStreaming(
            history: List<MessageParam>,
            onTextDelta: (String) -> Unit,
            completion: (Result<Message>) -> Unit,
        ): Closeable {
            val call = Call(history, onTextDelta, completion)
            requests += call
            return Closeable { call.cancelled = true }
        }

        fun next(): Call = checkNotNull(requests.poll(3, TimeUnit.SECONDS)) { "Expected model request" }
        override fun close() {}
    }

    private class InMemoryConversationRepository : ConversationRepository {
        private val items = LinkedHashMap<String, ChatConversation>()
        private var time = 1_000L

        override fun list(): List<ChatConversation> = items.values.sortedByDescending { it.updatedAtMillis }
        override fun get(id: String): ChatConversation? = items[id]
        override fun create(title: String): ChatConversation {
            val now = ++time
            return ChatConversation(ConversationCodec.newConversationId(), title, now, now, emptyList()).also {
                items[it.id] = it
            }
        }
        override fun appendMessage(conversationId: String, message: ChatMessage, autoTitlePrompt: String?): ChatConversation {
            val current = checkNotNull(items[conversationId])
            val title = if (autoTitlePrompt != null && current.messages.isEmpty() && current.title == "新对话") {
                ConversationCodec.autoTitle(autoTitlePrompt)
            } else current.title
            val next = current.copy(title = title, updatedAtMillis = ++time, messages = current.messages + message)
            items[conversationId] = next
            return next
        }
        override fun delete(id: String): List<ChatConversation> { items.remove(id); return list() }
        override fun resetUnreadable(): List<ChatConversation> { items.clear(); return emptyList() }
        override fun close() {}
    }

    private class RealWorkspaceCapabilities(private val session: WorkspaceSession) : TaskCapabilities {
        override fun currentDeviceInfoTarget() = DeviceInfoTarget(10150)
        override fun currentLinuxTarget(): LinuxTarget = error("unused")
        override fun currentDisplayTarget(): DisplayTarget = error("unused")
        override fun currentWorkspaceRoot() = WorkspaceRootTarget(10150, session.ensureRoot().canonicalFile.toPath())

        override fun prepareDeviceInfo(expected: DeviceInfoTarget) = immediate {
            ToolResult(mapOf("androidVersion" to "16", "apiLevel" to "36", "supportedAbis" to "arm64-v8a"))
        }
        override fun prepareCountDemoCsv(expected: LinuxTarget, canonicalCsv: Path): OwnedExecution = error("unused")
        override fun prepareDisplay(expected: DisplayTarget, action: DisplayAction): OwnedExecution = error("unused")

        override fun prepareWorkspaceList(expected: WorkspaceRootTarget) = immediate {
            val files = session.listFiles()
            ToolResult(mapOf(
                "count" to files.size.toString(),
                "files" to files.joinToString("\n") { "${it.relativePath} (${it.bytes} B)" },
            ))
        }
        override fun prepareWorkspaceRead(expected: WorkspaceRootTarget, relativePath: String) = immediate {
            val read = session.readTextFile(relativePath)
            ToolResult(mapOf("path" to read.relativePath, "content" to read.content, "bytes" to read.bytes.toString(), "sha256" to read.sha256))
        }
        override fun prepareWorkspaceWrite(expected: WorkspaceRootTarget, relativePath: String, content: String) = immediate {
            val written = session.writeTextFile(relativePath, content)
            ToolResult(mapOf("path" to written.relativePath, "bytes" to written.bytes.toString(), "sha256" to written.sha256,
                "status" to if (written.created) "created" else "updated"))
        }

        private fun immediate(run: () -> ToolResult) = object : OwnedExecution {
            override fun start(completion: (ExecutionOutcome) -> Unit) {
                completion(try { ExecutionOutcome.Success(run()) } catch (e: Exception) {
                    ExecutionOutcome.Failure("WORKSPACE_ERROR", e.message.orEmpty())
                })
            }
            override fun close() {}
        }
    }
}
