package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.ChatToolTrace
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class ChatScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun welcomeStageShowsCapabilitiesAndStarterPromptDispatchesSend() {
        val prompts = mutableListOf<String>()
        composeRule.setContent {
            TestChatHost(
                state = ChatUiState(),
                onAction = { action ->
                    if (action is ChatAction.SendPrompt && action.text != null) {
                        prompts += action.text
                    }
                },
            )
        }

        composeRule.onNodeWithText("能识图、会联网、懂你习惯的随身 AI 助手").assertIsDisplayed()
        composeRule.onNodeWithText("搜一下今天最热的 AI 与科技动态").assertIsDisplayed().performClick()

        assertEquals(1, prompts.size)
        assertTrue(prompts.single().contains("AI 与科技热点"))
    }

    @Test
    fun composerInputEnablesSendButtonAndDispatchesPrompt() {
        val sentPrompts = mutableListOf<String>()
        var uiState by mutableStateOf(ChatUiState())

        composeRule.setContent {
            TestChatHost(
                state = uiState,
                onAction = { action ->
                    when (action) {
                        is ChatAction.UpdateDraft -> uiState = uiState.copy(draft = action.text)
                        is ChatAction.SendPrompt -> {
                            sentPrompts += action.text ?: uiState.draft
                            uiState = uiState.copy(draft = "")
                        }
                        else -> Unit
                    }
                },
            )
        }

        composeRule.onNodeWithContentDescription("语音输入").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_composer_input").performTextInput("帮我整理今日科技简报")
        composeRule.onNodeWithContentDescription("发送消息").assertIsDisplayed().performClick()

        assertEquals(listOf("帮我整理今日科技简报"), sentPrompts)
        assertEquals("", uiState.draft)
    }

    @Test
    fun streamingPhaseRendersLiveStatusToolTraceAndMarkdown() {
        val conv = sampleConversation("conv-1", "科技简报", "帮我整理今日科技简报")
        val streamingState = ChatUiState(
            conversations = listOf(conv),
            filteredConversations = listOf(conv),
            activeConversation = conv,
            chatRuntime = ChatRuntimeStatus(
                phase = ChatPhase.STREAMING,
                conversationId = "conv-1",
                taskId = "task-1",
                streamingText = "已整理今天的核心科技简报。",
                pendingApproval = null,
                activeTools = listOf(
                    ChatToolTrace(
                        tool = "web.search",
                        status = "succeeded",
                        summary = "检索今日科技新闻",
                    ),
                ),
                rounds = 1,
                outputTokens = 42L,
                code = null,
                errorMessage = null,
                latestPreviewUri = null,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { TestChatHost(state = streamingState) }
        repeat(24) { composeRule.mainClock.advanceTimeByFrame() }

        composeRule.onNodeWithText("正在回复…").assertIsDisplayed()
        composeRule.onNodeWithText("✓ 联网搜索最新信息 · 检索今日科技新闻").assertIsDisplayed()
        composeRule.onNodeWithText("已整理今天的核心科技简报。", substring = true).assertIsDisplayed()
    }

    @Test
    fun waitingApprovalPhaseDisplaysApprovalCardAndDispatchesAllowReject() {
        val approvedNonces = mutableListOf<String>()
        val rejectedNonces = mutableListOf<String>()
        val conv = sampleConversation("conv-2", "文件写入", "帮我写入备忘录")
        val approval = PendingChatApproval(
            requestNonce = "nonce-approve-1",
            requestHash = "sha256-test-hash",
            tool = "workspace.write_file",
            target = "briefing.md",
            argumentsSummary = "写入 briefing.md",
        )
        val waitingState = ChatUiState(
            conversations = listOf(conv),
            filteredConversations = listOf(conv),
            activeConversation = conv,
            chatRuntime = DEFAULT_CHAT_RUNTIME_STATUS.copy(
                phase = ChatPhase.WAITING_APPROVAL,
                conversationId = "conv-2",
                taskId = "task-2",
                pendingApproval = approval,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TestChatHost(
                state = waitingState,
                onApproveWithHaptics = { approvedNonces += it },
                onAction = { action ->
                    if (action is ChatAction.DecideApproval && !action.approve) {
                        rejectedNonces += action.requestNonce
                    }
                },
            )
        }
        repeat(4) { composeRule.mainClock.advanceTimeByFrame() }

        composeRule.onNodeWithText("等待你的确认").assertIsDisplayed()
        composeRule.onNodeWithText("需要你确认此操作").assertIsDisplayed()
        composeRule.onNodeWithText("保存文件 · 写入 briefing.md").assertIsDisplayed()

        composeRule.onNodeWithText("允许执行").performClick()
        composeRule.onNodeWithText("拒绝").performClick()
        assertEquals(listOf("nonce-approve-1"), approvedNonces)
        assertEquals(listOf("nonce-approve-1"), rejectedNonces)
    }

    @Test
    fun budgetExhaustedAndFailedPhasesDispatchContinueRetryAndSwitchModel() {
        var continued = 0
        var retried = 0
        var switchedModel = 0
        val conv = sampleConversation("conv-3", "长任务", "分析长文档")
        var uiState by mutableStateOf(
            ChatUiState(
                conversations = listOf(conv),
                filteredConversations = listOf(conv),
                activeConversation = conv,
                chatRuntime = DEFAULT_CHAT_RUNTIME_STATUS.copy(
                    phase = ChatPhase.BUDGET_EXHAUSTED,
                    conversationId = "conv-3",
                    errorMessage = "本轮步数已达上限，进度已保存",
                ),
            ),
        )

        composeRule.setContent {
            TestChatHost(
                state = uiState,
                onOpenModelSwitcher = { switchedModel++ },
                onAction = { action ->
                    when (action) {
                        is ChatAction.ContinueAfterBudget -> continued++
                        is ChatAction.RetryLastUserMessage -> retried++
                        else -> Unit
                    }
                },
            )
        }

        composeRule.onNodeWithText("继续执行").assertIsDisplayed().performClick()
        assertEquals(1, continued)

        uiState = uiState.copy(
            chatRuntime = uiState.chatRuntime.copy(
                phase = ChatPhase.FAILED,
                errorMessage = "模型请求超时，请重试。",
            ),
        )
        composeRule.onNodeWithText("模型请求超时，请重试。").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        composeRule.onNodeWithText("切换模型").performClick()

        assertEquals(1, retried)
        assertEquals(1, switchedModel)
    }

    @Test
    fun drawerSearchFiltersConversationsAndSelectDispatchesId() {
        val convWeekly = sampleConversation("conv-weekly", "项目周报整理", "总结本周进度")
        val convWeather = sampleConversation("conv-weather", "北京天气查询", "明天需要带伞吗")
        val allConvs = listOf(convWeekly, convWeather)
        val selectedIds = mutableListOf<String>()

        var uiState by mutableStateOf(
            ChatUiState(
                conversations = allConvs,
                filteredConversations = allConvs,
                activeConversation = convWeekly,
            ),
        )

        composeRule.setContent {
            TestChatHost(
                state = uiState,
                initialDrawerValue = DrawerValue.Open,
                onAction = { action ->
                    when (action) {
                        is ChatAction.UpdateDrawerQuery -> {
                            val q = action.query.trim().lowercase()
                            val filtered = if (q.isEmpty()) {
                                allConvs
                            } else {
                                allConvs.filter { c ->
                                    c.title.lowercase().contains(q) ||
                                        c.messages.any { it.text.lowercase().contains(q) }
                                }
                            }
                            uiState = uiState.copy(
                                drawerQuery = action.query,
                                filteredConversations = filtered,
                            )
                        }
                        is ChatAction.SelectConversation -> selectedIds += action.conversationId
                        else -> Unit
                    }
                },
            )
        }

        composeRule.onNodeWithText("历史对话 (2)").assertIsDisplayed()
        composeRule.onNodeWithText("项目周报整理").assertIsDisplayed()
        composeRule.onNodeWithText("北京天气查询").assertIsDisplayed()

        composeRule.onNodeWithTag("chat_drawer_search").performTextInput("周报")
        composeRule.onNodeWithText("匹配结果 (1)").assertIsDisplayed()
        composeRule.onNodeWithText("项目周报整理").assertIsDisplayed()
        composeRule.onNodeWithText("北京天气查询").assertDoesNotExist()

        composeRule.onNodeWithText("项目周报整理").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(selectedIds.contains("conv-weekly"))
    }

    @Test
    fun pendingDeleteConversationDisplaysConfirmationDialogAndDispatchesConfirm() {
        val target = sampleConversation("conv-del", "临时草稿对话", "测试内容")
        var confirmed = 0
        var uiState by mutableStateOf(
            ChatUiState(
                conversations = listOf(target),
                filteredConversations = listOf(target),
                pendingDeleteConv = target,
            ),
        )

        composeRule.setContent {
            TestChatHost(
                state = uiState,
                onAction = { action ->
                    when (action) {
                        ChatAction.CancelDeleteConversation -> uiState = uiState.copy(pendingDeleteConv = null)
                        ChatAction.ConfirmDeleteConversation -> {
                            confirmed++
                            uiState = uiState.copy(pendingDeleteConv = null)
                        }
                        else -> Unit
                    }
                },
            )
        }

        composeRule.onNodeWithText("删除这段对话？").assertIsDisplayed()
        composeRule.onNodeWithText("确认删除").performClick()
        assertEquals(1, confirmed)
        composeRule.onNodeWithText("删除这段对话？").assertDoesNotExist()
    }

    @Composable
    private fun TestChatHost(
        state: ChatUiState,
        initialDrawerValue: DrawerValue = DrawerValue.Closed,
        onApproveWithHaptics: (String) -> Unit = {},
        onOpenModelSwitcher: () -> Unit = {},
        onAction: (ChatAction) -> Unit = {},
    ) {
        PocketRunTheme(preference = ThemePreference.LIGHT) {
            val drawerState = rememberDrawerState(initialDrawerValue)
            val listState = rememberLazyListState()
            ChatScaffold(
                state = state,
                drawerState = drawerState,
                listState = listState,
                autoFollowBottom = true,
                voiceListening = false,
                voicePartial = "",
                toastMessage = null,
                activity = null,
                onAutoFollowChanged = {},
                onDismissKeyboard = {},
                onOpenDrawer = {},
                onCloseDrawer = {},
                onJumpToBottom = {},
                onApproveWithHaptics = onApproveWithHaptics,
                onToggleVoice = {},
                onStopVoice = {},
                onOpenTasks = {},
                onOpenSettings = {},
                onOpenFiles = {},
                onOpenWireless = {},
                onOpenLiveScreen = {},
                onOpenVirtualDisplay = {},
                onOpenArtifact = {},
                onOpenMemory = {},
                onOpenModelSwitcher = onOpenModelSwitcher,
                onOpenDiagnostics = {},
                onLaunchQuickPopup = {},
                onAction = onAction,
            )
        }
    }

    private fun sampleConversation(id: String, title: String, userText: String): ChatConversation =
        ChatConversation(
            id = id,
            title = title,
            createdAtMillis = 1_750_000_000_000L,
            updatedAtMillis = 1_750_000_001_000L,
            messages = listOf(
                ChatMessage(
                    id = "m-$id",
                    role = "user",
                    text = userText,
                    timestampMillis = 1_750_000_000_000L,
                ),
            ),
        )
}
