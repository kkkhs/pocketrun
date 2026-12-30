package io.github.kkkhs.pocketrun.ui.feature.onboarding

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class OnboardingScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun welcomeStepDisplaysCapabilitiesAndProceedsToModelStep() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = { harness.finishedCount++ },
                )
            }
        }

        composeRule.onNodeWithText("你好，我是 PocketRun").assertIsDisplayed()
        composeRule.onNodeWithText("拍照识图与截图总结").assertIsDisplayed()
        composeRule.onNodeWithText("1 分钟连上 AI 开始使用").performClick()
        composeRule.onNodeWithText("连接你的大模型").assertIsDisplayed()
    }

    @Test
    fun welcomeStepSkipFinishesOnboardingImmediately() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = { harness.finishedCount++ },
                )
            }
        }

        composeRule.onNodeWithText("稍后配置，先进入主页").performClick()
        composeRule.waitForIdle()
        assertEquals(1, harness.finishedCount)
    }

    @Test
    fun selectingPresetsAutofillsEndpointAndModelFields() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = {},
                )
            }
        }

        composeRule.onNodeWithText("1 分钟连上 AI 开始使用").performClick()
        composeRule.onNodeWithText("Gemini 2.5 Flash（识图）").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_endpoint_input")
            .assertTextContains("https://generativelanguage.googleapis.com/v1beta/openai")
        composeRule.onNodeWithTag("onboarding_model_input")
            .assertTextContains("gemini-2.5-flash")

        composeRule.onNodeWithText("Claude Sonnet").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_endpoint_input")
            .assertTextContains("https://api.anthropic.com")
        composeRule.onNodeWithTag("onboarding_model_input")
            .assertTextContains("claude-sonnet-4-5")
    }

    @Test
    fun testConnectionDisplaysValidationErrorWhenApiKeyMissing() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = {},
                )
            }
        }

        composeRule.onNodeWithText("1 分钟连上 AI 开始使用").performClick()
        composeRule.onNodeWithText("测试连接").performClick()
        composeRule.onNodeWithText("请先填写 API Key。").assertIsDisplayed()
    }

    @Test
    fun customEndpointAndSyntheticKeyPassValidationAndFinishOnboarding() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = { harness.finishedCount++ },
                )
            }
        }

        composeRule.onNodeWithText("1 分钟连上 AI 开始使用").performClick()
        composeRule.onNodeWithTag("onboarding_endpoint_input").performTextClearance()
        composeRule.onNodeWithTag("onboarding_endpoint_input").performTextInput("https://example.invalid/v1")
        composeRule.onNodeWithTag("onboarding_model_input").performTextClearance()
        composeRule.onNodeWithTag("onboarding_model_input").performTextInput("custom-demo-model")
        composeRule.onNodeWithTag("onboarding_apikey_input").performTextInput("sk-test-synthetic-0000")

        composeRule.onNodeWithText("测试连接").performClick()
        composeRule.onNodeWithText("✓ 连接成功（88ms），可以安心保存！").assertIsDisplayed()

        composeRule.onNodeWithText("保存并进入对话").performClick()
        composeRule.waitForIdle()

        assertEquals(1, harness.finishedCount)
        assertEquals("https://example.invalid/v1", harness.savedEndpoint)
        assertEquals("custom-demo-model", harness.savedModel)
        assertEquals("sk-test-synthetic-0000", harness.savedApiKey)
    }

    @Test
    fun modelStepSkipFinishesOnboardingWithoutSaving() {
        val harness = TestHarness()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                OnboardingRoute(
                    viewModelFactory = harness.factory,
                    activity = null,
                    onFinished = { harness.finishedCount++ },
                )
            }
        }

        composeRule.onNodeWithText("1 分钟连上 AI 开始使用").performClick()
        composeRule.onNodeWithText("跳过").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, harness.finishedCount)
        assertEquals(null, harness.savedEndpoint)
    }

    private class TestHarness {
        var finishedCount = 0
        var savedEndpoint: String? = null
        var savedModel: String? = null
        var savedApiKey: String? = null

        private val viewModel = OnboardingViewModel(
            object : OnboardingModelPort {
                override suspend fun testConnection(
                    endpoint: String,
                    model: String,
                    apiKey: String,
                    protocol: String,
                ): Long {
                    if (apiKey.isBlank()) throw IllegalArgumentException("请先填写 API Key。")
                    return 88L
                }

                override suspend fun saveProfile(
                    id: String,
                    name: String,
                    endpoint: String,
                    model: String,
                    apiKey: String,
                    protocol: String,
                ) {
                    if (!endpoint.startsWith("https://") || apiKey.isBlank()) {
                        throw IllegalArgumentException("请输入有效的 HTTPS 地址与 API Key。")
                    }
                    savedEndpoint = endpoint
                    savedModel = model
                    savedApiKey = apiKey
                }
            },
        )

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
        }
    }
}
