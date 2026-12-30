package io.github.kkkhs.pocketrun.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbVirtualDisplayGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.AdbWirelessGateway
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.MemoryViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.VirtualDisplayViewModel
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupViewModel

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

        // Phase 4b: TasksViewModel
        // Phase 4B: ChatViewModel, SettingsViewModel, WorkspaceFilesViewModel,
        //           OnboardingViewModel, LiveScreenViewModel, QuickPromptViewModel
        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
