package io.github.kkkhs.pocketrun.ui.feature.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class SettingsScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun presetPillsAutofillEndpointModelAndProtocol() {
        var uiState by mutableStateOf(SettingsUiState())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = {},
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        if (action is SettingsAction.SelectPreset) {
                            uiState = uiState.copy(
                                profileName = action.preset.name,
                                endpoint = action.preset.endpoint,
                                model = action.preset.model,
                                protocol = action.preset.protocol,
                            )
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("DeepSeek Chat").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_endpoint_input").assertTextContains("https://api.deepseek.com/v1")
        composeRule.onNodeWithTag("settings_model_input").assertTextContains("deepseek-chat")
        assertEquals("openai", uiState.protocol)

        composeRule.onNodeWithText("Claude Sonnet").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_endpoint_input").assertTextContains("https://api.anthropic.com")
        composeRule.onNodeWithTag("settings_model_input").assertTextContains("claude-sonnet-4-5")
        assertEquals("anthropic", uiState.protocol)
    }

    @Test
    fun developerModeToggleShowsAndHidesDiagnosticsEntry() {
        var diagnosticsClicks = 0
        var uiState by mutableStateOf(SettingsUiState(developerMode = false))

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = { diagnosticsClicks++ },
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        if (action is SettingsAction.SetDeveloperMode) {
                            uiState = uiState.copy(developerMode = action.enabled)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("原生内核状态与 Linux 沙箱").assertDoesNotExist()
        composeRule.onNodeWithText("开发者模式").performScrollTo().performClick()
        composeRule.onNodeWithText("原生内核状态与 Linux 沙箱").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, diagnosticsClicks)

        composeRule.onNodeWithText("开发者模式").performScrollTo().performClick()
        composeRule.onNodeWithText("原生内核状态与 Linux 沙箱").assertDoesNotExist()
    }

    @Test
    fun appControlModeSwitcherUpdatesSelectedModeAndDescription() {
        var uiState by mutableStateOf(SettingsUiState(appControlMode = AppControlMode.AUTO))

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = {},
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        if (action is SettingsAction.SelectAppControlMode) {
                            uiState = uiState.copy(appControlMode = action.mode)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("无障碍直控").performScrollTo().performClick()
        assertEquals(AppControlMode.ACCESSIBILITY, uiState.appControlMode)
        composeRule.onNodeWithText(AppControlMode.ACCESSIBILITY.description).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("后台分身").performScrollTo().performClick()
        assertEquals(AppControlMode.VIRTUAL_DISPLAY, uiState.appControlMode)
        composeRule.onNodeWithText(AppControlMode.VIRTUAL_DISPLAY.description).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun approvalModeSelectionDispatchesChosenMode() {
        val selected = mutableListOf<ChatApprovalMode>()
        var uiState by mutableStateOf(SettingsUiState(approvalMode = ChatApprovalMode.AUTO_SAFE))

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = {},
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        if (action is SettingsAction.SelectApprovalMode) {
                            selected += action.mode
                            uiState = uiState.copy(approvalMode = action.mode)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("默认（每次确认）").performScrollTo().performClick()
        composeRule.onNodeWithText("全自动（连续执行）").performScrollTo().performClick()

        assertEquals(listOf(ChatApprovalMode.ASK_SENSITIVE, ChatApprovalMode.TURBO), selected)
    }

    @Test
    fun themePreferenceSelectionUpdatesPreference() {
        var uiState by mutableStateOf(SettingsUiState(themePreference = ThemePreference.SYSTEM))

        composeRule.setContent {
            PocketRunTheme(preference = uiState.themePreference) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = {},
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        if (action is SettingsAction.SelectThemePreference) {
                            uiState = uiState.copy(themePreference = action.preference)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText(ThemePreference.DARK.label).performScrollTo().performClick()
        assertEquals(ThemePreference.DARK, uiState.themePreference)

        composeRule.onNodeWithText(ThemePreference.LIGHT.label).performScrollTo().performClick()
        assertEquals(ThemePreference.LIGHT, uiState.themePreference)
    }

    @Test
    fun pendingDeleteProfileShowsConfirmationDialogAndConfirms() {
        val profile = ModelProfileSummary(
            id = "p-deepseek",
            name = "DeepSeek 主力",
            settings = ModelSettings(
                endpoint = "https://api.deepseek.com/v1",
                model = "deepseek-chat",
                protocol = ModelProtocol.OPENAI,
            ),
            active = true,
        )
        var confirmed = 0
        var uiState by mutableStateOf(
            SettingsUiState(
                profiles = listOf(profile),
                pendingDeleteProfile = profile,
            ),
        )

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                SettingsScreenContent(
                    state = uiState,
                    onBack = {},
                    onOpenDiagnostics = {},
                    onOpenWireless = {},
                    onOpenLiveScreen = {},
                    onAction = { action ->
                        when (action) {
                            SettingsAction.CancelDeleteProfile -> uiState = uiState.copy(pendingDeleteProfile = null)
                            SettingsAction.ConfirmDeleteProfile -> {
                                confirmed++
                                uiState = uiState.copy(profiles = emptyList(), pendingDeleteProfile = null)
                            }
                            else -> Unit
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("删除模型配置？").assertIsDisplayed()
        composeRule.onNodeWithText("确认删除").performClick()
        assertEquals(1, confirmed)
        composeRule.onNodeWithText("删除模型配置？").assertDoesNotExist()
    }
}
