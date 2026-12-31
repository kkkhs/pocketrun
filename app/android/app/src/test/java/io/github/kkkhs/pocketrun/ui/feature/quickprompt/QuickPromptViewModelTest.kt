package io.github.kkkhs.pocketrun.ui.feature.quickprompt

import android.app.Activity
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import io.github.kkkhs.pocketrun.ui.feature.chat.DEFAULT_CHAT_RUNTIME_STATUS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickPromptViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeQuickPromptChatPort : QuickPromptChatPort {
        override val bootstrapped = MutableStateFlow(false)
        override val chatRuntime = MutableStateFlow(DEFAULT_CHAT_RUNTIME_STATUS)

        var bootstrapCalls = 0
        var newConversationCalls = 0
        var cancelCalls = 0
        val sent = mutableListOf<Pair<String, ChatImageAttachment?>>()
        val approvals = mutableListOf<Pair<String, Boolean>>()
        var sendFailure: Throwable? = null

        override suspend fun bootstrap() {
            bootstrapCalls++
            bootstrapped.value = true
        }

        override suspend fun createNewConversation() {
            newConversationCalls++
        }

        override suspend fun sendChatMessage(
            prompt: String,
            includeMemory: Boolean,
            activity: Activity?,
            image: ChatImageAttachment?,
        ): ChatRuntimeStatus {
            sendFailure?.let { throw it }
            sent += prompt to image
            return chatRuntime.value
        }

        override suspend fun cancelChatTurn(): ChatRuntimeStatus {
            cancelCalls++
            chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS
            return chatRuntime.value
        }

        override suspend fun decideApproval(requestNonce: String, approve: Boolean): Boolean {
            approvals += requestNonce to approve
            return true
        }
    }

    @Test
    fun initializesBootstrapsImportsSharedImageSendsHandlesFailureAndApprovals() =
        runTest(mainDispatcherRule.testDispatcher) {
            val chatPort = FakeQuickPromptChatPort()
            val theme = MutableStateFlow(ThemePreference.DARK)
            val readiness = MutableStateFlow(
                AndroidHostReadiness(0, false, null, displayReady = true, displayEpoch = 1L, displayId = 2),
            )
            val sharedPhoto = ChatImageAttachment("/tmp/shared.jpg", 400, 300, 2048, "b64")
            val copied = mutableListOf<String>()

            val vm = QuickPromptViewModel(
                chatPort = chatPort,
                themePreferenceFlow = theme,
                readinessFlow = readiness,
                imageImporter = { sharedPhoto },
                copyToClipboard = {
                    copied += it
                    true
                },
            )
            val effects = mutableListOf<QuickPromptEffect>()
            val collector = launch { vm.effects.collect { effects += it } }

            vm.onAction(QuickPromptAction.Initialize("总结一下这张图", "content://share/img"))
            // Second Initialize call is idempotent and does not overwrite edits
            vm.onAction(QuickPromptAction.Initialize("ignored", null))
            advanceUntilIdle()
            assertEquals(1, chatPort.bootstrapCalls)
            assertEquals("总结一下这张图", vm.uiState.value.draft)
            assertEquals(sharedPhoto, vm.uiState.value.attachedImage)
            assertTrue(vm.uiState.value.displayReady)
            assertEquals(ThemePreference.DARK, vm.uiState.value.themePreference)

            // Send creates new conversation, emits DismissKeyboard, and clears draft/image
            vm.onAction(QuickPromptAction.Send(activity = null))
            advanceUntilIdle()
            assertEquals(1, chatPort.newConversationCalls)
            assertEquals(listOf("总结一下这张图" to sharedPhoto), chatPort.sent)
            assertEquals("", vm.uiState.value.draft)
            assertNull(vm.uiState.value.attachedImage)
            assertTrue(vm.uiState.value.sentInThisPopup)
            assertTrue(effects.contains(QuickPromptEffect.DismissKeyboard))

            // Failure restores draft and surfaces error
            chatPort.sendFailure = IllegalStateException("请先配置模型")
            vm.onAction(QuickPromptAction.UpdateDraft("查天气"))
            vm.onAction(QuickPromptAction.Send(activity = null))
            advanceUntilIdle()
            assertEquals("请先配置模型", vm.uiState.value.error)
            assertEquals("查天气", vm.uiState.value.draft)
            chatPort.sendFailure = null

            // Approval, cancel, and copy code
            chatPort.chatRuntime.value = DEFAULT_CHAT_RUNTIME_STATUS.copy(
                phase = ChatPhase.WAITING_APPROVAL,
                pendingApproval = PendingChatApproval("n-7", "h", "app.open", "t", "com.example"),
            )
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isActive)

            vm.onAction(QuickPromptAction.DecideApproval("n-7", false))
            vm.onAction(QuickPromptAction.CancelTurn)
            vm.onAction(QuickPromptAction.CopyCode("println(1)"))
            advanceUntilIdle()
            assertEquals(listOf("n-7" to false), chatPort.approvals)
            assertEquals(1, chatPort.cancelCalls)
            assertFalse(vm.uiState.value.isActive)
            assertEquals(listOf("println(1)"), copied)

            collector.cancel()
        }
}
