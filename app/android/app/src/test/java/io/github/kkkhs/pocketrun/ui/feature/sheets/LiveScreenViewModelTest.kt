package io.github.kkkhs.pocketrun.ui.feature.sheets

import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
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
class LiveScreenViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeLiveSessionPort : LiveScreenSessionPort {
        override val state = MutableStateFlow(LiveScreenUiState())
        var startResult = true
        var startCalls = 0
        val stopReasons = mutableListOf<String>()

        override fun startSession(minimizeToHome: Boolean): Boolean {
            startCalls++
            if (startResult) {
                state.value = LiveScreenUiState(active = true, stageLabel = "准备看屏")
            }
            return startResult
        }

        override fun stopSession(reason: String) {
            stopReasons += reason
            state.value = LiveScreenUiState(active = false)
        }
    }

    private class FakeLivePrefsPort : LiveScreenPrefsPort {
        override val showCursorOverlay = MutableStateFlow(true)
        override val showCaptionOverlay = MutableStateFlow(true)
        override val liveVoicePlayback = MutableStateFlow(true)

        override fun setShowCursorOverlay(enabled: Boolean) {
            showCursorOverlay.value = enabled
        }

        override fun setShowCaptionOverlay(enabled: Boolean) {
            showCaptionOverlay.value = enabled
        }

        override fun setLiveVoicePlayback(enabled: Boolean) {
            liveVoicePlayback.value = enabled
        }
    }

    @Test
    fun handlesReadinessMicPermissionTogglesAndSessionStartStop() =
        runTest(mainDispatcherRule.testDispatcher) {
            val a11y = MutableStateFlow(AccessibilityServiceState(connected = true))
            val session = FakeLiveSessionPort()
            val modelConfig = MutableStateFlow(ModelConfigUi(hasCredential = false))
            val prefs = FakeLivePrefsPort()
            var refreshCount = 0
            var openA11yCount = 0

            val vm = LiveScreenViewModel(
                accessibilityStateFlow = a11y,
                sessionPort = session,
                modelConfigFlow = modelConfig,
                prefsPort = prefs,
                readinessRefresher = { refreshCount++ },
                openAccessibilitySettings = {
                    openA11yCount++
                    true
                },
            )
            val effects = mutableListOf<LiveScreenEffect>()
            val collector = launch { vm.effects.collect { effects += it } }

            // Refresh & open settings
            vm.onAction(LiveScreenAction.RefreshReadiness)
            vm.onAction(LiveScreenAction.OpenAccessibilitySettings)
            advanceUntilIdle()
            assertEquals(1, refreshCount)
            assertEquals(1, openA11yCount)

            // Mic permission declined shows helpful hint; granted clears it
            vm.onAction(LiveScreenAction.UpdateMicPermission(granted = false, userDeclined = true))
            advanceUntilIdle()
            assertFalse(vm.uiState.value.micGranted)
            assertTrue(vm.uiState.value.hint.orEmpty().contains("麦克风"))

            vm.onAction(LiveScreenAction.UpdateMicPermission(granted = true, userDeclined = false))
            advanceUntilIdle()
            assertTrue(vm.uiState.value.micGranted)
            assertNull(vm.uiState.value.hint)

            // Overlay toggles
            vm.onAction(LiveScreenAction.SetShowCursorOverlay(false))
            vm.onAction(LiveScreenAction.SetShowCaptionOverlay(false))
            vm.onAction(LiveScreenAction.SetLiveVoicePlayback(false))
            advanceUntilIdle()
            assertFalse(vm.uiState.value.showCursorOverlay)
            assertFalse(vm.uiState.value.showCaptionOverlay)
            assertFalse(vm.uiState.value.liveVoicePlayback)

            // Start blocked when missing API key
            vm.onAction(LiveScreenAction.StartSession)
            advanceUntilIdle()
            assertEquals(0, session.startCalls)
            assertTrue(vm.uiState.value.hint.orEmpty().contains("API Key"))

            // Start failure when accessibility service detached
            modelConfig.value = ModelConfigUi(hasCredential = true)
            session.startResult = false
            vm.onAction(LiveScreenAction.StartSession)
            advanceUntilIdle()
            assertEquals(1, session.startCalls)
            assertTrue(vm.uiState.value.hint.orEmpty().contains("无障碍"))
            assertTrue(effects.isEmpty())

            // Start success dismisses sheet; stop session dismisses sheet
            session.startResult = true
            vm.onAction(LiveScreenAction.StartSession)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.liveActive)
            assertEquals(listOf(LiveScreenEffect.Dismiss), effects)

            vm.onAction(LiveScreenAction.StopSession)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.liveActive)
            assertEquals(listOf("已手动停止实时看屏"), session.stopReasons)
            assertEquals(2, effects.size)

            collector.cancel()
        }
}
