package io.github.kkkhs.pocketrun.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.ui.feature.chat.AndroidChatMediaPort
import io.github.kkkhs.pocketrun.ui.feature.chat.ChatViewModel
import io.github.kkkhs.pocketrun.ui.feature.chat.CoordinatorChatSessionPort
import io.github.kkkhs.pocketrun.ui.feature.chat.NavigatorChatSystemPort
import io.github.kkkhs.pocketrun.ui.feature.chat.RepositoryChatMissionPort
import io.github.kkkhs.pocketrun.ui.feature.chat.VoiceChatReadAloudPort
import io.github.kkkhs.pocketrun.ui.feature.files.RepositoryWorkspaceFilesPort
import io.github.kkkhs.pocketrun.ui.feature.files.WorkspaceFilesViewModel
import io.github.kkkhs.pocketrun.ui.feature.onboarding.OnboardingViewModel
import io.github.kkkhs.pocketrun.ui.feature.onboarding.RepositoryOnboardingModelPort
import io.github.kkkhs.pocketrun.ui.feature.quickprompt.AndroidQuickPromptImageImporter
import io.github.kkkhs.pocketrun.ui.feature.quickprompt.CoordinatorQuickPromptChatPort
import io.github.kkkhs.pocketrun.ui.feature.quickprompt.QuickPromptViewModel
import io.github.kkkhs.pocketrun.ui.feature.settings.RepositorySettingsModelPort
import io.github.kkkhs.pocketrun.ui.feature.settings.RepositorySettingsPreferencesPort
import io.github.kkkhs.pocketrun.ui.feature.settings.SettingsViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbVirtualDisplayGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbWirelessGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.ControllerLiveScreenSessionPort
import io.github.kkkhs.pocketrun.ui.feature.sheets.LiveScreenViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.MemoryViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.RepositoryLiveScreenPrefsPort
import io.github.kkkhs.pocketrun.ui.feature.sheets.VirtualDisplayViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupViewModel
import io.github.kkkhs.pocketrun.ui.feature.tasks.CoordinatorTasksChatPort
import io.github.kkkhs.pocketrun.ui.feature.tasks.TasksViewModel
import io.github.kkkhs.pocketrun.ui.feature.tasks.VoiceTasksSpeechPort

/**
 * Zero-reflection manual [ViewModelProvider.Factory] backed by [AppContainer].
 * Every feature screen and stateful sheet ViewModel is wired explicitly here.
 */
internal class PocketRunViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        WirelessSetupViewModel::class.java -> WirelessSetupViewModel(
            adbGateway = AdbWirelessGateway(container.adb),
            readinessRefresher = { container.readinessRepository.refresh() },
            openWirelessSettings = { container.systemNavigator.openWirelessDebuggingSettings() },
            exitSplitScreenFallback = { activity -> container.systemNavigator.exitSplitScreenIfNeeded(activity) },
        ) as T

        VirtualDisplayViewModel::class.java -> VirtualDisplayViewModel(
            gateway = AdbVirtualDisplayGateway(container.adb),
            readinessRefresher = { container.readinessRepository.refresh() },
        ) as T

        ArtifactViewModel::class.java -> ArtifactViewModel(
            workspaceRepository = container.workspaceRepository,
            copyToClipboard = { text -> container.systemNavigator.copyToClipboard(text) },
            shareText = { activity, text -> container.systemNavigator.shareText(activity, text) },
        ) as T

        MemoryViewModel::class.java -> MemoryViewModel(
            memoryRepository = container.memoryRepository,
        ) as T

        LiveScreenViewModel::class.java -> LiveScreenViewModel(
            accessibilityStateFlow = container.accessibilityBridge.state,
            sessionPort = ControllerLiveScreenSessionPort(container.liveScreen),
            modelConfigFlow = container.modelRepository.modelConfig,
            prefsPort = RepositoryLiveScreenPrefsPort(container.preferences),
            readinessRefresher = { container.readinessRepository.refresh() },
            openAccessibilitySettings = { container.systemNavigator.openAccessibilitySettings() },
        ) as T

        TasksViewModel::class.java -> TasksViewModel(
            missionRepository = container.missionRepository,
            chatPort = CoordinatorTasksChatPort(
                chatCoordinator = container.chatCoordinator,
                scheduledTaskRunner = container.scheduledTaskRunner,
            ),
            speechPort = VoiceTasksSpeechPort(container.voiceReadAloud),
        ) as T

        ChatViewModel::class.java -> ChatViewModel(
            chatPort = CoordinatorChatSessionPort(container.chatCoordinator),
            modelConfigFlow = container.modelRepository.modelConfig,
            modelProfilesFlow = container.modelRepository.modelProfiles,
            readinessFlow = container.readinessRepository.readiness,
            missionPort = RepositoryChatMissionPort(container.missionRepository),
            approvalModeFlow = container.preferences.approvalMode,
            developerModeFlow = container.preferences.developerMode,
            accessibilityStateFlow = container.accessibilityBridge.state,
            liveScreenStateFlow = container.liveScreen.state,
            readAloudPort = VoiceChatReadAloudPort(container.voiceReadAloud),
            workspaceFilesFlow = container.workspaceRepository.workspaceFiles,
            memoryFlow = container.memoryRepository.memory,
            systemPort = NavigatorChatSystemPort(container.systemNavigator),
            mediaPort = AndroidChatMediaPort(container.appContext),
        ) as T

        SettingsViewModel::class.java -> SettingsViewModel(
            modelPort = RepositorySettingsModelPort(container.modelRepository),
            preferencesPort = RepositorySettingsPreferencesPort(
                preferences = container.preferences,
                onApprovalModeChanged = container.chatCoordinator::setApprovalMode,
            ),
            readinessFlow = container.readinessRepository.readiness,
            accessibilityStateFlow = container.accessibilityBridge.state,
            liveScreenStateFlow = container.liveScreen.state,
        ) as T

        WorkspaceFilesViewModel::class.java -> WorkspaceFilesViewModel(
            filesPort = RepositoryWorkspaceFilesPort(container.workspaceRepository),
        ) as T

        OnboardingViewModel::class.java -> OnboardingViewModel(
            modelPort = RepositoryOnboardingModelPort(container.modelRepository),
        ) as T

        QuickPromptViewModel::class.java -> QuickPromptViewModel(
            chatPort = CoordinatorQuickPromptChatPort(container.chatCoordinator),
            themePreferenceFlow = container.preferences.themePreference,
            readinessFlow = container.readinessRepository.readiness,
            imageImporter = AndroidQuickPromptImageImporter(container.appContext),
            copyToClipboard = { text -> container.systemNavigator.copyToClipboard(text) },
        ) as T

        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
