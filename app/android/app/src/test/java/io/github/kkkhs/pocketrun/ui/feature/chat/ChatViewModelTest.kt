package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private data class SentCall(
        val prompt: String,
        val includeMemory: Boolean,
        val image: ChatImageAttachment?,
    )

    private class FakeChatSessionPort : ChatSessionPort {
        override val chatRuntime = MutableStateFlow(DEFAULT_CHAT_RUNTIME_STATUS)
        override val conversations = MutableStateFlow<List<ChatConversation>>(emptyList())
        override val activeConversation = MutableStateFlow<ChatConversation?>(null)

        val sentCalls = mutableListOf<SentCall>()
        val approvalDecisions = mutableListOf<Pair<String, Boolean>>()
        val deletedIds = mutableListOf<String>()
        val selectedIds = mutableListOf<String?>()
        var newConversationCalls = 0
        var cancelCalls = 0
        var lastApprovalMode: ChatApprovalMode? = null
        var sendFailure: Throwable? = null
        var approvalFailure: Throwable? = null

        override suspend fun createNewConversation() {
            newConversationCalls++
        }

        override suspend fun selectConversation(conversationId: String?) {
            selectedIds += conversationId
            activeConversation.value = conversations.value.firstOrNull { it.id == conversationId }
        }

        override suspend fun deleteConversation(conversationId: String) {
            deletedIds += conversationId
            conversations.value = conversations.value.filterNot { it.id == conversationId }
            if (activeConversation.value?.id == conversationId) {
                activeConversation.value = conversations.value.firstOrNull()
            }
        }

        override suspend fun sendChatMessage(
            prompt: String,
            includeMemory: Boolean,
            activity: Activity?,
            image: ChatImageAttachment?,
        ): ChatRuntimeStatus {
            sendFailure?.let { throw it }
            sentCalls += SentCall(prompt, includeMemory, image)
            return chatRuntime.value
        }

        override suspend fun cancelChatTurn(): ChatRuntimeStatus {
            cancelCalls++
            chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS
            return chatRuntime.value
        }

        override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean {
            approvalFailure?.let { throw it }
            approvalDecisions += requestNonce to approve
            return true
        }

        override fun setApprovalMode(mode: ChatApprovalMode) {
            lastApprovalMode = mode
        }
    }

    private class FakeChatMissionPort : ChatMissionPort {
        override val scheduledTasks = MutableStateFlow<List<ScheduledTask>>(emptyList())
        override val inboxItems = MutableStateFlow<List<AgentInboxItem>>(emptyList())
        val pinned = mutableListOf<Triple<String, String, String?>>()

        override suspend fun pinMessageToInbox(
            title: String,
            content: String,
            conversationId: String?,
        ): List<AgentInboxItem> {
            pinned += Triple(title, content, conversationId)
            return inboxItems.value
        }
    }

    private class FakeChatReadAloudPort : ChatReadAloudPort {
        override val speakingItemId = MutableStateFlow<String?>(null)
        var unavailableMessage: String? = null
        val spoken = mutableListOf<Pair<String, String>>()

        override fun toggleSpeak(itemId: String, markdownText: String, onUnavailable: (String) -> Unit) {
            val err = unavailableMessage
            if (err != null) {
                onUnavailable(err)
                return
            }
            spoken += itemId to markdownText
            speakingItemId.value = if (speakingItemId.value == itemId) null else itemId
        }
    }

    private class FakeChatSystemPort : ChatSystemPort {
        val copied = mutableListOf<String>()
        val shared = mutableListOf<String>()
        val dismissedHashes = mutableListOf<String>()
        var nextClipboardSuggestion: ClipboardSuggestion? = null

        override fun copyToClipboard(text: String): Boolean {
            copied += text
            return true
        }

        override fun shareText(activity: Activity?, text: String): Boolean {
            shared += text
            return true
        }

        override fun peekClipboardSuggestion(): ClipboardSuggestion? = nextClipboardSuggestion

        override fun dismissClipboardSuggestion(hash: String) {
            dismissedHashes += hash
        }
    }

    private class FakeChatMediaPort : ChatMediaPort {
        var importResult: Result<ChatImageAttachment> = Result.success(
            ChatImageAttachment(
                localPath = "/tmp/img_1.jpg",
                width = 800,
                height = 600,
                bytes = 12_345,
                base64Data = "abc",
            ),
        )
        val loadedByPath = mutableMapOf<String, ChatImageAttachment>()
        var cameraUriResult: Result<String> = Result.success("content://pocketrun/camera/cap_1.jpg")

        override suspend fun importImageAttachment(uriString: String): ChatImageAttachment =
            importResult.getOrThrow()

        override fun loadImageAttachment(localPath: String): ChatImageAttachment? = loadedByPath[localPath]

        override fun createCameraCaptureUri(): String = cameraUriResult.getOrThrow()
    }

    private class Harness(
        enableElapsedTicker: Boolean = false,
        var nowMillis: Long = 10_000L,
    ) {
        val chatPort = FakeChatSessionPort()
        val modelConfig = MutableStateFlow(ModelConfigUi(model = "qwen3.8-max", hasCredential = true))
        val modelProfiles = MutableStateFlow(
            listOf(
                ModelProfileSummary(
                    id = "p1",
                    name = "通义深度",
                    settings = ModelSettings(
                        endpoint = "https://example.com",
                        model = "qwen3.8-max",
                        protocol = ModelProtocol.OPENAI,
                    ),
                    active = true,
                ),
            ),
        )
        val readiness = MutableStateFlow(
            DEFAULT_CHAT_READINESS.copy(
                displayReady = true,
                activeEngine = DisplayEngineKind.VIRTUAL_DISPLAY,
                virtualDisplayReady = true,
                virtualDisplayId = 2,
            ),
        )
        val missionPort = FakeChatMissionPort()
        val approvalMode = MutableStateFlow(ChatApprovalMode.AUTO_SAFE)
        val developerMode = MutableStateFlow(false)
        val accessibilityState = MutableStateFlow(AccessibilityServiceState())
        val liveScreenState = MutableStateFlow(LiveScreenUiState())
        val readAloudPort = FakeChatReadAloudPort()
        val workspaceFiles = MutableStateFlow(listOf(WorkspaceFileItem("notes.md", 120)))
        val memory = MutableStateFlow(MemorySnapshot(revision = "1", notes = emptyList()))
        val systemPort = FakeChatSystemPort()
        val mediaPort = FakeChatMediaPort()

        val viewModel = ChatViewModel(
            chatPort = chatPort,
            modelConfigFlow = modelConfig,
            modelProfilesFlow = modelProfiles,
            readinessFlow = readiness,
            missionPort = missionPort,
            approvalModeFlow = approvalMode,
            developerModeFlow = developerMode,
            accessibilityStateFlow = accessibilityState,
            liveScreenStateFlow = liveScreenState,
            readAloudPort = readAloudPort,
            workspaceFilesFlow = workspaceFiles,
            memoryFlow = memory,
            systemPort = systemPort,
            mediaPort = mediaPort,
            clockMillis = { nowMillis },
            elapsedTickMs = 1_000L,
            enableElapsedTicker = enableElapsedTicker,
        )
    }

    @Test
    fun sendsPromptHandlesFailureRollbackCancelsApprovesAndContinuesAfterBudget() =
        runTest(mainDispatcherRule.testDispatcher) {
            val h = Harness()
            val effects = mutableListOf<ChatUiEffect>()
            val collector = launch { h.viewModel.effects.collect { effects += it } }

            // 1. Send prompt with attached image clears draft/image and emits effects
            val img = ChatImageAttachment("/tmp/p.jpg", 640, 480, 4096, "base64")
            h.mediaPort.importResult = Result.success(img)
            h.viewModel.onAction(ChatAction.ImportImageUri("content://gallery/1", fromCamera = false))
            h.viewModel.onAction(ChatAction.UpdateDraft("  看看这张图  "))
            advanceUntilIdle()
            assertEquals(img, h.viewModel.uiState.value.attachedImage)

            h.viewModel.onAction(ChatAction.SendPrompt())
            advanceUntilIdle()
            assertEquals("", h.viewModel.uiState.value.draft)
            assertNull(h.viewModel.uiState.value.attachedImage)
            assertEquals(1, h.chatPort.sentCalls.size)
            assertEquals("看看这张图", h.chatPort.sentCalls.single().prompt)
            assertEquals(img, h.chatPort.sentCalls.single().image)
            assertTrue(h.chatPort.sentCalls.single().includeMemory)
            assertTrue(effects.contains(ChatUiEffect.DismissKeyboard))
            assertTrue(effects.contains(ChatUiEffect.ScrollToBottom))

            // 2. Send failure restores draft and attached image and surfaces sendError
            h.chatPort.sendFailure = IllegalStateException("模型连接失败")
            h.viewModel.onAction(ChatAction.ImportImageUri("content://gallery/2", fromCamera = false))
            h.viewModel.onAction(ChatAction.UpdateDraft("重试文案"))
            advanceUntilIdle()
            h.viewModel.onAction(ChatAction.SendPrompt())
            advanceUntilIdle()
            assertEquals("模型连接失败", h.viewModel.uiState.value.sendError)
            assertEquals("重试文案", h.viewModel.uiState.value.draft)
            assertEquals(img, h.viewModel.uiState.value.attachedImage)
            h.chatPort.sendFailure = null

            // 3. Approval decision & cancel turn
            h.chatPort.chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS.copy(
                phase = ChatPhase.WAITING_APPROVAL,
                pendingApproval = PendingChatApproval("nonce-1", "h", "app.tap", "t", "x=1"),
            )
            advanceUntilIdle()
            assertTrue(h.viewModel.uiState.value.isActiveTurn)

            h.viewModel.onAction(ChatAction.DecideApproval("nonce-1", true))
            h.viewModel.onAction(ChatAction.CancelTurn)
            advanceUntilIdle()
            assertEquals(listOf("nonce-1" to true), h.chatPort.approvalDecisions)
            assertEquals(1, h.chatPort.cancelCalls)
            assertFalse(h.viewModel.uiState.value.isActiveTurn)

            // 4. 200-step budget exhaustion continuation
            h.viewModel.onAction(ChatAction.RemoveAttachedImage)
            h.chatPort.chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS.copy(phase = ChatPhase.BUDGET_EXHAUSTED)
            advanceUntilIdle()
            h.viewModel.onAction(ChatAction.ContinueAfterBudget())
            advanceUntilIdle()
            assertEquals(ChatViewModel.CONTINUE_BUDGET_PROMPT, h.chatPort.sentCalls.last().prompt)

            collector.cancel()
        }

    @Test
    fun filtersDrawerConversationsConfirmsDeleteAndHandlesClipboardAndMediaEffects() =
        runTest(mainDispatcherRule.testDispatcher) {
            val h = Harness()
            val c1 = ChatConversation(
                id = "c1",
                title = "出行计划",
                createdAtMillis = 1L,
                updatedAtMillis = 2L,
                messages = listOf(ChatMessage("m1", "user", "去成都吃火锅", 1L)),
            )
            val c2 = ChatConversation(
                id = "c2",
                title = "周报整理",
                createdAtMillis = 1L,
                updatedAtMillis = 3L,
                messages = listOf(ChatMessage("m2", "assistant", "已完成周报摘要", 2L)),
            )
            h.chatPort.conversations.value = listOf(c1, c2)
            h.chatPort.activeConversation.value = c1
            val effects = mutableListOf<ChatUiEffect>()
            val collector = launch { h.viewModel.effects.collect { effects += it } }
            advanceUntilIdle()

            // Drawer keyword search matches message body as well as title
            h.viewModel.onAction(ChatAction.UpdateDrawerQuery("火锅"))
            advanceUntilIdle()
            assertEquals(listOf("c1"), h.viewModel.uiState.value.filteredConversations.map { it.id })

            h.viewModel.onAction(ChatAction.ClearDrawerQuery)
            advanceUntilIdle()
            assertEquals(2, h.viewModel.uiState.value.filteredConversations.size)

            // Select & create conversation close drawer
            h.viewModel.onAction(ChatAction.SelectConversation("c2", closeDrawer = true))
            advanceUntilIdle()
            assertEquals("c2", h.viewModel.uiState.value.activeConversation?.id)
            assertTrue(effects.contains(ChatUiEffect.CloseDrawer))

            h.viewModel.onAction(ChatAction.CreateNewConversation)
            advanceUntilIdle()
            assertEquals(1, h.chatPort.newConversationCalls)

            // Two-step delete confirmation
            h.viewModel.onAction(ChatAction.RequestDeleteConversation(c1))
            advanceUntilIdle()
            assertEquals("c1", h.viewModel.uiState.value.pendingDeleteConv?.id)

            h.viewModel.onAction(ChatAction.CancelDeleteConversation)
            advanceUntilIdle()
            assertNull(h.viewModel.uiState.value.pendingDeleteConv)
            assertTrue(h.chatPort.deletedIds.isEmpty())

            h.viewModel.onAction(ChatAction.RequestDeleteConversation(c1))
            h.viewModel.onAction(ChatAction.ConfirmDeleteConversation)
            advanceUntilIdle()
            assertNull(h.viewModel.uiState.value.pendingDeleteConv)
            assertEquals(listOf("c1"), h.chatPort.deletedIds)

            // Clipboard suggestion peek, dismiss, and accept
            val clip = ClipboardSuggestion("hash-1", true, "总结刚复制的链接（example.com）", "请总结 https://example.com")
            h.systemPort.nextClipboardSuggestion = clip
            h.viewModel.onAction(ChatAction.RefreshClipboardSuggestion(delayMs = 0L))
            advanceUntilIdle()
            assertEquals(clip, h.viewModel.uiState.value.clipboardSuggestion)

            h.viewModel.onAction(ChatAction.DismissClipboardSuggestion)
            advanceUntilIdle()
            assertNull(h.viewModel.uiState.value.clipboardSuggestion)
            assertEquals(listOf("hash-1"), h.systemPort.dismissedHashes)

            h.viewModel.onAction(ChatAction.RefreshClipboardSuggestion(delayMs = 0L))
            advanceUntilIdle()
            h.viewModel.onAction(ChatAction.AcceptClipboardSuggestion())
            advanceUntilIdle()
            assertNull(h.viewModel.uiState.value.clipboardSuggestion)
            assertEquals(clip.prompt, h.chatPort.sentCalls.last().prompt)

            // Gallery & camera one-shot effects
            h.viewModel.onAction(ChatAction.RequestGalleryPick)
            h.viewModel.onAction(ChatAction.RequestCameraCapture)
            advanceUntilIdle()
            assertTrue(effects.contains(ChatUiEffect.LaunchGalleryPicker))
            assertTrue(effects.contains(ChatUiEffect.LaunchCameraCapture("content://pocketrun/camera/cap_1.jpg")))

            collector.cancel()
        }

    @Test
    fun togglesReadAloudMemoryTracesRegeneratesWithImageAndTracksElapsedSeconds() =
        runTest(mainDispatcherRule.testDispatcher) {
            val h = Harness(enableElapsedTicker = true, nowMillis = 10_000L)
            val restoredImg = ChatImageAttachment("/tmp/old.jpg", 300, 300, 1024, "old")
            h.mediaPort.loadedByPath["/tmp/old.jpg"] = restoredImg
            val userMsg = ChatMessage("u1", "user", "识别这张票据", 1L, imagePath = "/tmp/old.jpg")
            val conv = ChatConversation("c1", "报销", 1L, 2L, listOf(userMsg))
            h.chatPort.conversations.value = listOf(conv)
            h.chatPort.activeConversation.value = conv
            h.missionPort.scheduledTasks.value = listOf(
                ScheduledTask("s1", "早报", "搜热点", ScheduleKind.DAILY, 8, 30, 4, true, 1L, 2L),
            )
            h.missionPort.inboxItems.value = listOf(
                AgentInboxItem(
                    id = "in1",
                    kind = InboxItemKind.BRIEFING,
                    title = "早报",
                    summary = "内容",
                    conversationId = "c1",
                    createdAtMillis = 1L,
                    status = InboxItemStatus.UNREAD,
                ),
            )

            val effects = mutableListOf<ChatUiEffect>()
            val collector = launch { h.viewModel.effects.collect { effects += it } }
            runCurrent()

            assertEquals(1, h.viewModel.uiState.value.enabledScheduledCount)
            assertEquals(1, h.viewModel.uiState.value.unreadInboxCount)
            assertEquals("PocketRun · 深度", h.viewModel.uiState.value.activeProfileLabel)

            // Memory toggle & approval mode
            h.viewModel.onAction(ChatAction.ToggleIncludeMemory(false))
            h.viewModel.onAction(ChatAction.SelectApprovalMode(ChatApprovalMode.TURBO))
            runCurrent()
            assertFalse(h.viewModel.uiState.value.includeMemory)
            assertEquals(ChatApprovalMode.TURBO, h.chatPort.lastApprovalMode)
            assertTrue(effects.contains(ChatUiEffect.ShowToast("已关闭偏好记忆附带")))

            // Regenerate restores historical image attachment
            h.viewModel.onAction(ChatAction.RegenerateFromMessage(userMsg))
            runCurrent()
            assertEquals(restoredImg, h.chatPort.sentCalls.last().image)
            assertFalse(h.chatPort.sentCalls.last().includeMemory)

            // Copy, pin, traces toggle, read-aloud toggle & unavailable error toast
            h.viewModel.onAction(ChatAction.CopyText("hello"))
            h.viewModel.onAction(ChatAction.PinToInbox("重要总结"))
            h.viewModel.onAction(ChatAction.ToggleTraces("a1"))
            h.viewModel.onAction(ChatAction.ToggleSpeak("a1", "朗读文本"))
            runCurrent()
            assertEquals(listOf("hello"), h.systemPort.copied)
            assertEquals(Triple("报销", "重要总结", "c1"), h.missionPort.pinned.single())
            assertTrue("a1" in h.viewModel.uiState.value.expandedTraces)
            assertEquals("a1", h.viewModel.uiState.value.speakingItemId)
            assertTrue(effects.contains(ChatUiEffect.ShowToast("已复制到剪贴板")))
            assertTrue(effects.contains(ChatUiEffect.ShowToast("已收藏到「今日动态」")))

            h.readAloudPort.unavailableMessage = "语音引擎不可用"
            h.viewModel.onAction(ChatAction.ToggleSpeak("a1", "朗读文本"))
            runCurrent()
            assertTrue(effects.contains(ChatUiEffect.ShowToast("语音引擎不可用")))

            // Active-turn elapsed seconds ticker starts and resets cleanly on IDLE
            h.chatPort.chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS.copy(
                phase = ChatPhase.STREAMING,
                taskId = "t-1",
            )
            runCurrent()
            assertEquals(0, h.viewModel.uiState.value.elapsedSec)

            h.nowMillis = 12_000L
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(2, h.viewModel.uiState.value.elapsedSec)

            h.chatPort.chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS
            runCurrent()
            assertEquals(0, h.viewModel.uiState.value.elapsedSec)

            collector.cancel()
        }

    @Test
    fun pureFormattingHelpersProduceExpectedLabelsAndArtifacts() {
        assertEquals("PocketRun · 深度", consumerHeaderLabel("deepseek-reasoner", "DS"))
        assertEquals("PocketRun · 极速", consumerHeaderLabel("gemini-flash", "Flash"))
        assertEquals("PocketRun · 视觉", consumerHeaderLabel("qwen-vl", "VL"))
        assertEquals("通义 Qwen 3.8 Max", friendlyModelLabel("qwen3.8-max"))
        assertEquals("联网搜索最新信息", friendlyToolLabel("web.search"))
        val paths = extractArtifactPaths(
            listOf(
                ChatToolTrace("workspace.write_file", "ok", "saved notes/plan.md and report.json"),
                ChatToolTrace("web.search", "ok", "ignored https://a.com/x.md"),
                ChatToolTrace("workspace.read_file", "ok", "read notes/plan.md"),
            ),
        )
        assertEquals(listOf("notes/plan.md", "report.json"), paths)
    }
}
