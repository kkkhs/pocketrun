package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class LiveScreenSheetUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unauthorizedStateShowsEnableAccessibilityCtaAndOpensSystemSettings() {
        val harness = TestHarness(accessibilityConnected = false)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = { harness.dismissCount++ },
                    onOpenWireless = { harness.openWirelessCount++ },
                )
            }
        }

        composeRule.onNodeWithText("去开启 ›").assertIsDisplayed()
        composeRule.onNodeWithText("前往系统设置开启「PocketRun 手势」›")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, harness.openA11ySettingsCount)
    }

    @Test
    fun grantingAccessibilitySwitchesCtaToStartSessionAndDismissesOnSuccess() {
        val harness = TestHarness(accessibilityConnected = false, hasCredential = true)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = { harness.dismissCount++ },
                    onOpenWireless = { harness.openWirelessCount++ },
                )
            }
        }

        composeRule.onNodeWithText("前往系统设置开启「PocketRun 手势」›").performScrollTo().assertIsDisplayed()

        harness.accessibilityFlow.value = AccessibilityServiceState(connected = true, epoch = 2L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("已就绪").assertIsDisplayed()
        composeRule.onNodeWithText("开始实时看屏（自动悬浮到桌面）")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(1, harness.startedCount)
        assertTrue(harness.liveStateFlow.value.active)
        assertEquals(1, harness.dismissCount)
    }

    @Test
    fun activeLiveSessionDisplaysStopCtaAndStopsSession() {
        val harness = TestHarness(accessibilityConnected = true, liveActive = true)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = { harness.dismissCount++ },
                    onOpenWireless = { harness.openWirelessCount++ },
                )
            }
        }

        composeRule.onNodeWithText("停止实时看屏")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, harness.stoppedCount)
        assertFalse(harness.liveStateFlow.value.active)
        assertEquals(1, harness.dismissCount)
    }

    @Test
    fun overlayAndVoicePlaybackSwitchesUpdatePreferences() {
        val harness = TestHarness(accessibilityConnected = true)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = {},
                    onOpenWireless = {},
                )
            }
        }

        composeRule.onNodeWithText("可视化操作指针").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertFalse(harness.cursorOverlay.value)

        composeRule.onNodeWithText("悬浮字幕与控制窗").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertFalse(harness.captionOverlay.value)

        composeRule.onNodeWithText("控屏语音自动播报").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertFalse(harness.voicePlayback.value)
    }

    @Test
    fun startSessionWithoutModelCredentialDisplaysHintWithoutDismissing() {
        val harness = TestHarness(accessibilityConnected = true, hasCredential = false)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = { harness.dismissCount++ },
                    onOpenWireless = {},
                )
            }
        }

        composeRule.onNodeWithText("开始实时看屏（自动悬浮到桌面）")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("请先在「设置与模型」中配置并保存模型 API Key。").performScrollTo().assertIsDisplayed()
        assertEquals(0, harness.startedCount)
        assertEquals(0, harness.dismissCount)
    }

    @Test
    fun wirelessFallbackLinkDismissesSheetAndOpensWirelessSetup() {
        val harness = TestHarness(accessibilityConnected = false)
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                LiveScreenSheet(
                    viewModelFactory = harness.factory,
                    onDismiss = { harness.dismissCount++ },
                    onOpenWireless = { harness.openWirelessCount++ },
                )
            }
        }

        composeRule.onNodeWithText("想在后台不打扰主屏？切换无线 ADB 手机分身 ›")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, harness.dismissCount)
        assertEquals(1, harness.openWirelessCount)
    }

    private class TestHarness(
        accessibilityConnected: Boolean,
        liveActive: Boolean = false,
        hasCredential: Boolean = true,
    ) {
        val accessibilityFlow = MutableStateFlow(AccessibilityServiceState(connected = accessibilityConnected))
        val liveStateFlow = MutableStateFlow(
            LiveScreenUiState(
                active = liveActive,
                stageLabel = if (liveActive) "实时看屏中" else "",
            ),
        )
        val modelConfigFlow = MutableStateFlow(ModelConfigUi(hasCredential = hasCredential))
        val cursorOverlay = MutableStateFlow(true)
        val captionOverlay = MutableStateFlow(true)
        val voicePlayback = MutableStateFlow(true)

        var openA11ySettingsCount = 0
        var startedCount = 0
        var stoppedCount = 0
        var dismissCount = 0
        var openWirelessCount = 0

        private val viewModel = LiveScreenViewModel(
            accessibilityStateFlow = accessibilityFlow,
            sessionPort = object : LiveScreenSessionPort {
                override val state: StateFlow<LiveScreenUiState> = liveStateFlow
                override fun startSession(minimizeToHome: Boolean): Boolean {
                    startedCount++
                    liveStateFlow.value = LiveScreenUiState(active = true, stageLabel = "实时看屏中")
                    return true
                }

                override fun stopSession(reason: String) {
                    stoppedCount++
                    liveStateFlow.value = LiveScreenUiState(active = false)
                }
            },
            modelConfigFlow = modelConfigFlow,
            prefsPort = object : LiveScreenPrefsPort {
                override val showCursorOverlay: StateFlow<Boolean> = cursorOverlay
                override val showCaptionOverlay: StateFlow<Boolean> = captionOverlay
                override val liveVoicePlayback: StateFlow<Boolean> = voicePlayback
                override fun setShowCursorOverlay(enabled: Boolean) {
                    cursorOverlay.value = enabled
                }

                override fun setShowCaptionOverlay(enabled: Boolean) {
                    captionOverlay.value = enabled
                }

                override fun setLiveVoicePlayback(enabled: Boolean) {
                    voicePlayback.value = enabled
                }
            },
            readinessRefresher = {},
            openAccessibilitySettings = {
                openA11ySettingsCount++
                true
            },
        )

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
        }
    }
}
