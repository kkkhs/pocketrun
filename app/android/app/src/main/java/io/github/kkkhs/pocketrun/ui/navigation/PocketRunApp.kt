package io.github.kkkhs.pocketrun.ui.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kkkhs.pocketrun.QuickPromptActivity
import io.github.kkkhs.pocketrun.di.AppContainer
import io.github.kkkhs.pocketrun.di.PocketRunViewModelFactory
import io.github.kkkhs.pocketrun.ui.feature.chat.ChatRoute
import io.github.kkkhs.pocketrun.ui.feature.files.WorkspaceFilesRoute
import io.github.kkkhs.pocketrun.ui.feature.onboarding.OnboardingRoute
import io.github.kkkhs.pocketrun.ui.feature.settings.SettingsRoute
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactSheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.DiagnosticsSheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.DiagnosticsUiState
import io.github.kkkhs.pocketrun.ui.feature.sheets.LiveScreenSheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.MemorySheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.ModelQuickSwitcherSheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.ModelQuickSwitcherUiState
import io.github.kkkhs.pocketrun.ui.feature.sheets.VirtualDisplaySheet
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupSheet
import io.github.kkkhs.pocketrun.ui.feature.tasks.TasksRoute
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private enum class AppRoute {
    CHAT,
    TASKS,
    SETTINGS,
    FILES,
}

@Composable
internal fun PocketRunApp(
    container: AppContainer,
    activity: Activity?,
    viewModelFactory: ViewModelProvider.Factory = remember(container) { PocketRunViewModelFactory(container) },
    openPhoneTwinTrigger: StateFlow<Int> = MutableStateFlow(0),
    openTasksTrigger: StateFlow<Int> = MutableStateFlow(0),
    openConversationRequest: StateFlow<String?> = MutableStateFlow(null),
    onConversationRequestConsumed: () -> Unit = {},
) {
    val themePref by container.preferences.themePreference.collectAsStateWithLifecycle()
    val bootstrapped by container.chatCoordinator.bootstrapped.collectAsStateWithLifecycle()
    val modelConfig by container.modelRepository.modelConfig.collectAsStateWithLifecycle()
    val modelProfiles by container.modelRepository.modelProfiles.collectAsStateWithLifecycle()
    val developerMode by container.preferences.developerMode.collectAsStateWithLifecycle()
    val chatRuntime by container.chatCoordinator.chatRuntime.collectAsStateWithLifecycle()
    val readiness by container.readinessRepository.readiness.collectAsStateWithLifecycle()
    val adbStatus by container.adb.status.collectAsStateWithLifecycle()
    val backendInfo by container.adb.backendInfo.collectAsStateWithLifecycle()
    val twinTriggerCount by openPhoneTwinTrigger.collectAsStateWithLifecycle()
    val tasksTriggerCount by openTasksTrigger.collectAsStateWithLifecycle()
    val requestedConversationId by openConversationRequest.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var route by remember { mutableStateOf(AppRoute.CHAT) }
    var dismissedOnboarding by remember { mutableStateOf(false) }
    var prefillPrompt by remember { mutableStateOf<String?>(null) }

    var showWirelessSheet by remember { mutableStateOf(false) }
    var showLiveScreenSheet by remember { mutableStateOf(false) }
    var activeVirtualDisplayId by remember { mutableStateOf<Int?>(null) }
    var activeArtifactPath by remember { mutableStateOf<String?>(null) }
    var showMemorySheet by remember { mutableStateOf(false) }
    var showModelSwitcher by remember { mutableStateOf(false) }
    var switchingModelProfile by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var preparingLinux by remember { mutableStateOf(false) }
    var diagnosticsNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        container.chatCoordinator.bootstrap()
    }

    LaunchedEffect(twinTriggerCount, bootstrapped) {
        if (bootstrapped && twinTriggerCount > 0) {
            route = AppRoute.CHAT
            val virtualId = readiness.virtualDisplayId
            if (readiness.virtualDisplayReady && virtualId != null) {
                activeVirtualDisplayId = virtualId
            } else if (readiness.accessibilityReady) {
                showLiveScreenSheet = true
            } else {
                showWirelessSheet = true
            }
        }
    }

    LaunchedEffect(tasksTriggerCount, bootstrapped) {
        if (bootstrapped && tasksTriggerCount > 0) {
            route = AppRoute.TASKS
        }
    }

    LaunchedEffect(requestedConversationId, bootstrapped) {
        val convId = requestedConversationId
        if (bootstrapped && !convId.isNullOrBlank()) {
            route = AppRoute.CHAT
            runCatching { container.chatCoordinator.selectConversation(convId) }
            onConversationRequestConsumed()
        }
    }

    BackHandler(enabled = route != AppRoute.CHAT) {
        route = AppRoute.CHAT
    }

    PocketRunTheme(preference = themePref) {
        val colors = LocalPocketColors.current
        when {
            !bootstrapped -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize().background(colors.background),
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            }
            !modelConfig.hasCredential && !dismissedOnboarding -> {
                OnboardingRoute(
                    viewModelFactory = viewModelFactory,
                    activity = activity,
                    onFinished = { dismissedOnboarding = true },
                )
            }
            route == AppRoute.TASKS -> {
                TasksRoute(
                    viewModelFactory = viewModelFactory,
                    activity = activity,
                    onBack = { route = AppRoute.CHAT },
                    onOpenConversation = { convId ->
                        scope.launch {
                            runCatching { container.chatCoordinator.selectConversation(convId) }
                            route = AppRoute.CHAT
                        }
                    },
                )
            }
            route == AppRoute.SETTINGS -> {
                SettingsRoute(
                    viewModelFactory = viewModelFactory,
                    onBack = { route = AppRoute.CHAT },
                    onOpenDiagnostics = { showDiagnostics = true },
                    onOpenWireless = { showWirelessSheet = true },
                    onOpenLiveScreen = { showLiveScreenSheet = true },
                )
            }
            route == AppRoute.FILES -> {
                WorkspaceFilesRoute(
                    viewModelFactory = viewModelFactory,
                    onBack = { route = AppRoute.CHAT },
                    onOpenFile = { path -> activeArtifactPath = path },
                    onAskInChat = { prompt ->
                        prefillPrompt = prompt
                        route = AppRoute.CHAT
                    },
                )
            }
            else -> {
                ChatRoute(
                    viewModelFactory = viewModelFactory,
                    activity = activity,
                    prefillPrompt = prefillPrompt,
                    onPrefillConsumed = { prefillPrompt = null },
                    onOpenTasks = { route = AppRoute.TASKS },
                    onOpenSettings = { route = AppRoute.SETTINGS },
                    onOpenFiles = { route = AppRoute.FILES },
                    onOpenWireless = { showWirelessSheet = true },
                    onOpenLiveScreen = { showLiveScreenSheet = true },
                    onOpenVirtualDisplay = { id -> activeVirtualDisplayId = id },
                    onOpenArtifact = { path -> activeArtifactPath = path },
                    onOpenMemory = { showMemorySheet = true },
                    onOpenModelSwitcher = { showModelSwitcher = true },
                    onOpenDiagnostics = { showDiagnostics = true },
                    onLaunchQuickPopup = {
                        activity?.startActivity(
                            Intent(activity, QuickPromptActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            },
                        )
                    },
                )
            }
        }

        if (showWirelessSheet) {
            WirelessSetupSheet(
                viewModelFactory = viewModelFactory,
                activity = activity,
                onDismiss = { showWirelessSheet = false },
                onReady = { showWirelessSheet = false },
            )
        }

        if (showLiveScreenSheet) {
            LiveScreenSheet(
                viewModelFactory = viewModelFactory,
                onDismiss = { showLiveScreenSheet = false },
                onOpenWireless = { showWirelessSheet = true },
            )
        }

        activeVirtualDisplayId?.let { displayId ->
            VirtualDisplaySheet(
                viewModelFactory = viewModelFactory,
                displayId = displayId,
                agentActive = chatRuntime.phase.name in setOf("STREAMING", "TOOL_EXECUTING", "WAITING_APPROVAL"),
                onStopAgent = {
                    scope.launch { runCatching { container.chatCoordinator.cancelChatTurn() } }
                },
                onDismiss = { activeVirtualDisplayId = null },
                onReleased = { activeVirtualDisplayId = null },
            )
        }

        activeArtifactPath?.let { path ->
            ArtifactSheet(
                viewModelFactory = viewModelFactory,
                filePath = path,
                onDismiss = { activeArtifactPath = null },
                onCopied = {},
            )
        }

        if (showMemorySheet) {
            MemorySheet(
                viewModelFactory = viewModelFactory,
                onDismiss = { showMemorySheet = false },
            )
        }

        if (showModelSwitcher) {
            ModelQuickSwitcherSheet(
                state = ModelQuickSwitcherUiState(
                    profiles = modelProfiles,
                    developerMode = developerMode,
                    switching = switchingModelProfile,
                ),
                onSelectProfile = { profileId ->
                    scope.launch {
                        switchingModelProfile = true
                        runCatching { container.modelRepository.activateProfile(profileId) }
                        switchingModelProfile = false
                        showModelSwitcher = false
                    }
                },
                onDismiss = { showModelSwitcher = false },
                onOpenSettings = { route = AppRoute.SETTINGS },
            )
        }

        if (showDiagnostics) {
            DiagnosticsSheet(
                state = DiagnosticsUiState(
                    adbConnected = adbStatus.connected,
                    adbUid = adbStatus.uid,
                    backendRunning = backendInfo.running,
                    backendPid = backendInfo.pid,
                    backendUid = backendInfo.uid,
                    virtualDisplayReady = readiness.virtualDisplayReady,
                    virtualDisplayId = readiness.virtualDisplayId,
                    accessibilityReady = readiness.accessibilityReady,
                    activeEngineWireName = readiness.activeEngine.wireName,
                    linuxReady = readiness.linuxReady,
                    rootfsGeneration = readiness.rootfsGeneration,
                    preparingLinux = preparingLinux,
                    note = diagnosticsNote,
                ),
                onPrepareLinux = {
                    scope.launch {
                        preparingLinux = true
                        diagnosticsNote = null
                        runCatching { container.readinessRepository.prepareLinuxEnvironment() }
                            .onSuccess { diagnosticsNote = "Linux 沙箱已就绪。" }
                            .onFailure { diagnosticsNote = it.message ?: "当前设备或系统版本不支持内置 Linux 沙箱。" }
                        preparingLinux = false
                    }
                },
                onRefreshStatus = {
                    scope.launch {
                        container.readinessRepository.refresh()
                        container.adb.getBackendStatus()
                        diagnosticsNote = "状态已刷新。"
                    }
                },
                onDismiss = {
                    diagnosticsNote = null
                    showDiagnostics = false
                },
            )
        }
    }
}
