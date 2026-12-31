package io.github.kkkhs.pocketrun.ui.feature.settings

import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.LiveScreenUiState
import io.github.kkkhs.pocketrun.ModelConfigUi
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.taskhost.ModelProtocol
import io.github.kkkhs.pocketrun.taskhost.ModelSettings
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeSettingsModelPort : SettingsModelPort {
        override val modelConfig = MutableStateFlow(ModelConfigUi(hasCredential = false))
        override val modelProfiles = MutableStateFlow<List<ModelProfileSummary>>(emptyList())

        var testResult: Result<Long> = Result.success(185L)
        var saveFailure: Throwable? = null
        var activateFailure: Throwable? = null
        var deleteFailure: Throwable? = null
        val savedProfiles = mutableListOf<String>()
        val activatedIds = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()

        override suspend fun saveProfile(
            id: String,
            name: String,
            endpoint: String,
            model: String,
            apiKey: String,
            protocol: String,
        ) {
            saveFailure?.let { throw it }
            savedProfiles += "$id|$name|$model|$protocol"
            modelConfig.value = ModelConfigUi(endpoint, model, hasCredential = true, protocol = protocol)
        }

        override suspend fun testConnection(
            endpoint: String,
            model: String,
            apiKey: String,
            protocol: String,
        ): Long = testResult.getOrThrow()

        override suspend fun activateProfile(id: String) {
            activateFailure?.let { throw it }
            activatedIds += id
            val target = modelProfiles.value.firstOrNull { it.id == id }
            if (target != null) {
                modelConfig.value = ModelConfigUi(
                    endpoint = target.settings.endpoint,
                    model = target.settings.model,
                    hasCredential = true,
                    protocol = target.settings.protocol.wireName,
                )
            }
        }

        override suspend fun deleteProfile(id: String) {
            deleteFailure?.let { throw it }
            deletedIds += id
            modelProfiles.value = modelProfiles.value.filterNot { it.id == id }
        }
    }

    private class FakeSettingsPrefsPort : SettingsPreferencesPort {
        override val approvalMode = MutableStateFlow(ChatApprovalMode.AUTO_SAFE)
        override val themePreference = MutableStateFlow(ThemePreference.SYSTEM)
        override val developerMode = MutableStateFlow(false)
        override val appControlMode = MutableStateFlow(AppControlMode.AUTO)
        override val showCursorOverlay = MutableStateFlow(true)
        override val showCaptionOverlay = MutableStateFlow(true)
        override val liveVoicePlayback = MutableStateFlow(true)

        override fun setApprovalMode(mode: ChatApprovalMode) {
            approvalMode.value = mode
        }

        override fun setThemePreference(preference: ThemePreference) {
            themePreference.value = preference
        }

        override fun setDeveloperMode(enabled: Boolean) {
            developerMode.value = enabled
        }

        override fun setAppControlMode(mode: AppControlMode) {
            appControlMode.value = mode
        }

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
    fun selectsPresetTestsConnectionSavesActivatesAndDeletesProfilesWithConfirmation() =
        runTest(mainDispatcherRule.testDispatcher) {
            val modelPort = FakeSettingsModelPort()
            val prefsPort = FakeSettingsPrefsPort()
            val readiness = MutableStateFlow(
                AndroidHostReadiness(0, false, null, false, null, null, virtualDisplayReady = true),
            )
            val a11y = MutableStateFlow(AccessibilityServiceState(connected = true))
            val live = MutableStateFlow(LiveScreenUiState(active = true, stageLabel = "正在看屏"))

            val p1 = ModelProfileSummary(
                id = "deepseek",
                name = "DeepSeek Chat",
                settings = ModelSettings("https://api.deepseek.com/v1", "deepseek-chat", ModelProtocol.OPENAI),
                active = false,
            )
            modelPort.modelProfiles.value = listOf(p1)

            val vm = SettingsViewModel(modelPort, prefsPort, readiness, a11y, live)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.virtualDisplayReady)
            assertTrue(vm.uiState.value.accessibilityConnected)
            assertTrue(vm.uiState.value.liveScreenActive)

            // Select preset & test connection
            val anthropicPreset = BUILTIN_MODEL_PRESETS.first { it.id == "anthropic" }
            vm.onAction(SettingsAction.SelectPreset(anthropicPreset))
            vm.onAction(SettingsAction.UpdateApiKey("sk-ant-test"))
            vm.onAction(SettingsAction.TestConnection)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.notice.orEmpty().contains("185ms"))
            assertNull(vm.uiState.value.error)

            // Save profile clears apiKey input and shows notice
            vm.onAction(SettingsAction.SaveModelProfile)
            advanceUntilIdle()
            assertEquals("", vm.uiState.value.apiKey)
            assertTrue(vm.uiState.value.notice.orEmpty().contains("Keystore"))
            assertEquals(1, modelPort.savedProfiles.size)

            // Test connection failure surfaces error
            modelPort.testResult = Result.failure(IllegalStateException("401 Unauthorized"))
            vm.onAction(SettingsAction.TestConnection)
            advanceUntilIdle()
            assertEquals("401 Unauthorized", vm.uiState.value.error)

            // Activate profile updates notice and syncs form fields from modelConfig
            vm.onAction(SettingsAction.ActivateProfile(p1))
            advanceUntilIdle()
            assertEquals(listOf("deepseek"), modelPort.activatedIds)
            assertEquals("deepseek-chat", vm.uiState.value.model)
            assertEquals("https://api.deepseek.com/v1", vm.uiState.value.endpoint)

            // Two-step delete confirmation
            vm.onAction(SettingsAction.RequestDeleteProfile(p1))
            advanceUntilIdle()
            assertEquals("deepseek", vm.uiState.value.pendingDeleteProfile?.id)
            vm.onAction(SettingsAction.CancelDeleteProfile)
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeleteProfile)
            assertTrue(modelPort.deletedIds.isEmpty())

            vm.onAction(SettingsAction.RequestDeleteProfile(p1))
            vm.onAction(SettingsAction.ConfirmDeleteProfile)
            advanceUntilIdle()
            assertEquals(listOf("deepseek"), modelPort.deletedIds)
            assertTrue(vm.uiState.value.profiles.isEmpty())
        }

    @Test
    fun updatesAllPreferenceTogglesAndModes() =
        runTest(mainDispatcherRule.testDispatcher) {
            val modelPort = FakeSettingsModelPort()
            val prefsPort = FakeSettingsPrefsPort()
            val vm = SettingsViewModel(
                modelPort = modelPort,
                preferencesPort = prefsPort,
                readinessFlow = MutableStateFlow(AndroidHostReadiness(0, false, null, false, null, null)),
                accessibilityStateFlow = MutableStateFlow(AccessibilityServiceState()),
                liveScreenStateFlow = MutableStateFlow(LiveScreenUiState()),
            )

            vm.onAction(SettingsAction.SelectApprovalMode(ChatApprovalMode.TURBO))
            vm.onAction(SettingsAction.SelectThemePreference(ThemePreference.DARK))
            vm.onAction(SettingsAction.SelectAppControlMode(AppControlMode.ACCESSIBILITY))
            vm.onAction(SettingsAction.SetShowCursorOverlay(false))
            vm.onAction(SettingsAction.SetShowCaptionOverlay(false))
            vm.onAction(SettingsAction.SetLiveVoicePlayback(false))
            vm.onAction(SettingsAction.SetDeveloperMode(true))
            advanceUntilIdle()

            assertEquals(ChatApprovalMode.TURBO, vm.uiState.value.approvalMode)
            assertEquals(ThemePreference.DARK, vm.uiState.value.themePreference)
            assertEquals(AppControlMode.ACCESSIBILITY, vm.uiState.value.appControlMode)
            assertFalse(vm.uiState.value.showCursorOverlay)
            assertFalse(vm.uiState.value.showCaptionOverlay)
            assertFalse(vm.uiState.value.liveVoicePlayback)
            assertTrue(vm.uiState.value.developerMode)
            assertEquals("深度思考 · 适合复杂分析与长任务", settingsProfileHint("claude-sonnet-4-5"))
        }
}
