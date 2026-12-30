package io.github.kkkhs.pocketrun.ui.feature.onboarding

import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import io.github.kkkhs.pocketrun.ui.feature.settings.BUILTIN_MODEL_PRESETS
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class OnboardingViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeOnboardingModelPort : OnboardingModelPort {
        var testResult: Result<Long> = Result.success(120L)
        var saveFailure: Throwable? = null
        val saved = mutableListOf<String>()

        override suspend fun testConnection(
            endpoint: String,
            model: String,
            apiKey: String,
            protocol: String,
        ): Long = testResult.getOrThrow()

        override suspend fun saveProfile(
            id: String,
            name: String,
            endpoint: String,
            model: String,
            apiKey: String,
            protocol: String,
        ) {
            saveFailure?.let { throw it }
            saved += "$id|$model|$protocol|$apiKey"
        }
    }

    @Test
    fun stepsThroughWelcomePresetTestSaveAndSkipWithEffects() =
        runTest(mainDispatcherRule.testDispatcher) {
            val port = FakeOnboardingModelPort()
            val vm = OnboardingViewModel(port)
            val effects = mutableListOf<OnboardingEffect>()
            val collector = launch { vm.effects.collect { effects += it } }

            assertEquals(OnboardingStep.WELCOME, vm.uiState.value.step)
            vm.onAction(OnboardingAction.ProceedToModelSetup)
            assertEquals(OnboardingStep.MODEL, vm.uiState.value.step)

            val deepseek = BUILTIN_MODEL_PRESETS.first { it.id == "deepseek" }
            vm.onAction(OnboardingAction.SelectPreset(deepseek))
            vm.onAction(OnboardingAction.UpdateApiKey("sk-ds-123"))
            assertEquals(deepseek.endpoint, vm.uiState.value.endpoint)
            assertEquals(deepseek.model, vm.uiState.value.model)

            // Test connection success & failure
            vm.onAction(OnboardingAction.TestConnection)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.notice.orEmpty().contains("120ms"))
            assertNull(vm.uiState.value.error)

            port.testResult = Result.failure(IllegalStateException("密钥无效"))
            vm.onAction(OnboardingAction.TestConnection)
            advanceUntilIdle()
            assertEquals("密钥无效", vm.uiState.value.error)

            // Wireless sheet toggle
            vm.onAction(OnboardingAction.OpenWirelessSheet)
            assertTrue(vm.uiState.value.showWirelessSheet)
            vm.onAction(OnboardingAction.DismissWirelessSheet)
            assertFalse(vm.uiState.value.showWirelessSheet)

            // Save failure keeps user on screen, success emits Finished
            port.saveFailure = IllegalArgumentException("API Key 不能为空")
            vm.onAction(OnboardingAction.SaveAndFinish)
            advanceUntilIdle()
            assertEquals("API Key 不能为空", vm.uiState.value.error)
            assertTrue(effects.isEmpty())

            port.saveFailure = null
            vm.onAction(OnboardingAction.SaveAndFinish)
            advanceUntilIdle()
            assertEquals(listOf("deepseek|deepseek-chat|openai|sk-ds-123"), port.saved)
            assertEquals(listOf(OnboardingEffect.Finished), effects)

            // Skip also emits Finished
            vm.onAction(OnboardingAction.Skip)
            advanceUntilIdle()
            assertEquals(2, effects.size)

            collector.cancel()
        }
}
