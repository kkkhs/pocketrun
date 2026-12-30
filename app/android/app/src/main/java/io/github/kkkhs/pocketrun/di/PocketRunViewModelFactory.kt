package io.github.kkkhs.pocketrun.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.ui.feature.chat.AndroidChatMediaPort
import io.github.kkkhs.pocketrun.ui.feature.chat.ChatViewModel
import io.github.kkkhs.pocketrun.ui.feature.chat.CoordinatorChatSessionPort
import io.github.kkkhs.pocketrun.ui.feature.chat.NavigatorChatSystemPort
import io.github.kkkhs.pocketrun.ui.feature.chat.RepositoryChatMissionPort
import io.github.kkkhs.pocketrun.ui.feature.chat.VoiceChatReadAloudPort
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbVirtualDisplayGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbWirelessGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.MemoryViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.VirtualDisplayViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupViewModel
import io.github.kkkhs.pocketrun.ui.feature.tasks.CoordinatorTasksChatPort
import io.github.kkkhs.pocketrun.ui.feature.tasks.TasksViewModel
import io.github.kkkhs.pocketrun.ui.feature.tasks.VoiceTasksSpeechPort

/**
 * Zero-reflection manual [ViewModelProvider.Factory] backed by [AppContainer].
 * Feature ViewModels are registered explicitly here as each screen migrates in Phase 4.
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

        // Phase 4d: SettingsViewModel, WorkspaceFilesViewModel,
        //           OnboardingViewModel, LiveScreenViewModel, QuickPromptViewModel
        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
