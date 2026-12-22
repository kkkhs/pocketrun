package io.github.kkkhs.pocketrun.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.kkkhs.pocketrun.PocketRunAccessibilityService
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.QuickPromptActivity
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
    runtime: PocketRunRuntime,
    activity: Activity?,
    openPhoneTwinTrigger: StateFlow<Int> = MutableStateFlow(0),
    openTasksTrigger: StateFlow<Int> = MutableStateFlow(0),
    openConversationRequest: StateFlow<String?> = MutableStateFlow(null),
    onConversationRequestConsumed: () -> Unit = {},
) {
    val themePref by runtime.agent.themePreference.collectAsState()
    val bootstrapped by runtime.agent.bootstrapped.collectAsState()
    val modelConfig by runtime.agent.modelConfig.collectAsState()
    val chatRuntime by runtime.agent.chatRuntime.collectAsState()
    val readiness by runtime.agent.readiness.collectAsState()
    val twinTriggerCount by openPhoneTwinTrigger.collectAsState()
    val tasksTriggerCount by openTasksTrigger.collectAsState()
    val requestedConversationId by openConversationRequest.collectAsState()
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
    var showDiagnostics by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runtime.agent.bootstrap()
    }

    LaunchedEffect(twinTriggerCount, bootstrapped) {
        if (bootstrapped && twinTriggerCount > 0) {
            route = AppRoute.CHAT
            val id = readiness.displayId
            if (readiness.displayReady && id != null && id > 0 && id != PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID) {
                activeVirtualDisplayId = id
            } else if (readiness.displayReady && id == PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID) {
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
            runCatching { runtime.agent.selectConversation(convId) }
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
                OnboardingScreen(
                    runtime = runtime,
                    activity = activity,
                    onFinished = { dismissedOnboarding = true },
                )
            }
            route == AppRoute.TASKS -> {
                TasksScreen(
                    runtime = runtime,
                    activity = activity,
                    onBack = { route = AppRoute.CHAT },
                    onOpenConversation = { convId ->
                        scope.launch {
                            runCatching { runtime.agent.selectConversation(convId) }
                            route = AppRoute.CHAT
                        }
                    },
                )
            }
            route == AppRoute.SETTINGS -> {
                SettingsScreen(
                    runtime = runtime,
                    onBack = { route = AppRoute.CHAT },
                    onOpenDiagnostics = { showDiagnostics = true },
                    onOpenWireless = { showWirelessSheet = true },
                    onOpenLiveScreen = { showLiveScreenSheet = true },
                )
            }
            route == AppRoute.FILES -> {
                WorkspaceFilesScreen(
                    runtime = runtime,
                    onBack = { route = AppRoute.CHAT },
                    onOpenFile = { path -> activeArtifactPath = path },
                    onAskInChat = { prompt ->
                        prefillPrompt = prompt
                        route = AppRoute.CHAT
                    },
                )
            }
            else -> {
                ChatScreen(
                    runtime = runtime,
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
                runtime = runtime,
                activity = activity,
                onDismiss = { showWirelessSheet = false },
                onReady = { showWirelessSheet = false },
            )
        }

        if (showLiveScreenSheet) {
            LiveScreenSheet(
                runtime = runtime,
                onDismiss = { showLiveScreenSheet = false },
                onOpenWireless = { showWirelessSheet = true },
            )
        }

        activeVirtualDisplayId?.let { displayId ->
            VirtualDisplaySheet(
                runtime = runtime,
                displayId = displayId,
                agentActive = chatRuntime.phase.name in setOf("STREAMING", "TOOL_EXECUTING", "WAITING_APPROVAL"),
                onStopAgent = {
                    scope.launch { runCatching { runtime.agent.cancelChatTurn() } }
                },
                onDismiss = { activeVirtualDisplayId = null },
                onReleased = { activeVirtualDisplayId = null },
            )
        }

        activeArtifactPath?.let { path ->
            ArtifactSheet(
                runtime = runtime,
                filePath = path,
                onDismiss = { activeArtifactPath = null },
                onCopied = {},
            )
        }

        if (showMemorySheet) {
            MemorySheet(
                runtime = runtime,
                onDismiss = { showMemorySheet = false },
            )
        }

        if (showModelSwitcher) {
            ModelQuickSwitcherSheet(
                runtime = runtime,
                onDismiss = { showModelSwitcher = false },
                onOpenSettings = { route = AppRoute.SETTINGS },
            )
        }

        if (showDiagnostics) {
            DiagnosticsSheet(
                runtime = runtime,
                onDismiss = { showDiagnostics = false },
            )
        }
    }
}
