package io.github.kkkhs.pocketrun.di

import android.app.Application
import android.content.Context
import android.util.Log
import io.github.kkkhs.pocketrun.AdbController
import io.github.kkkhs.pocketrun.AgentForegroundService
import io.github.kkkhs.pocketrun.BuildConfig
import io.github.kkkhs.pocketrun.LiveVoiceScreenController
import io.github.kkkhs.pocketrun.PocketRunController
import io.github.kkkhs.pocketrun.ScheduledTaskScheduler
import io.github.kkkhs.pocketrun.VoiceReadAloudController
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.core.preferences.SharedPreferencesStorage
import io.github.kkkhs.pocketrun.core.system.AndroidForegroundNotificationSink
import io.github.kkkhs.pocketrun.core.system.ForegroundNotificationCoordinator
import io.github.kkkhs.pocketrun.core.system.SystemSettingsNavigator
import io.github.kkkhs.pocketrun.domain.chat.BuildDefaultModelSeeder
import io.github.kkkhs.pocketrun.domain.chat.ChatSessionCoordinator
import io.github.kkkhs.pocketrun.domain.chat.DefaultModelSeedConfig
import io.github.kkkhs.pocketrun.domain.memory.AndroidMemoryStorage
import io.github.kkkhs.pocketrun.domain.memory.MemoryRepository
import io.github.kkkhs.pocketrun.domain.mission.AndroidAgentInboxStorage
import io.github.kkkhs.pocketrun.domain.mission.MissionRepository
import io.github.kkkhs.pocketrun.domain.mission.ScheduledTaskRunner
import io.github.kkkhs.pocketrun.domain.model.AndroidModelCredentialStorage
import io.github.kkkhs.pocketrun.domain.model.ModelConfigRepository
import io.github.kkkhs.pocketrun.domain.readiness.HostReadinessRepository
import io.github.kkkhs.pocketrun.domain.workspace.AndroidTextDocumentImporter
import io.github.kkkhs.pocketrun.domain.workspace.AndroidWorkspaceStorage
import io.github.kkkhs.pocketrun.domain.workspace.WorkspaceRepository
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.control.DeviceControlRouter
import io.github.kkkhs.pocketrun.engine.live.AndroidLiveVoiceOutputPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveOverlayPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveScreenCapturePort
import io.github.kkkhs.pocketrun.engine.live.CoordinatorLiveChatTurnPort
import io.github.kkkhs.pocketrun.engine.live.NoOpLiveForegroundPort
import io.github.kkkhs.pocketrun.taskhost.AgentInboxStore
import io.github.kkkhs.pocketrun.taskhost.AndroidTaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.ConversationStore
import io.github.kkkhs.pocketrun.taskhost.MemoryStore
import io.github.kkkhs.pocketrun.taskhost.ModelCredentialStore
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskStore
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Process-scoped manual dependency injection contract wiring all infrastructure,
 * control engines, domain repositories, and coordinators with zero reflection or global singletons.
 */
internal interface AppContainer : Closeable {
    val appContext: Context
    val preferences: AppPreferencesRepository
    val foregroundTracker: AppForegroundTracker
    val systemNavigator: SystemSettingsNavigator
    val accessibilityBridge: AccessibilityBridge
    val voiceReadAloud: VoiceReadAloudController
    val adb: AdbController
    val controlRouter: DeviceControlRouter
    val modelRepository: ModelConfigRepository
    val memoryRepository: MemoryRepository
    val workspaceRepository: WorkspaceRepository
    val missionRepository: MissionRepository
    val readinessRepository: HostReadinessRepository
    val chatCoordinator: ChatSessionCoordinator
    val scheduledTaskRunner: ScheduledTaskRunner
    val liveScreen: LiveVoiceScreenController
    val foregroundNotifications: ForegroundNotificationCoordinator
    val agent: PocketRunController

    fun initializeProcessComponents()
}

/**
 * Single-process production implementation of [AppContainer] owned by [io.github.kkkhs.pocketrun.MainApplication].
 */
internal class PocketRunAppContainer(
    private val application: Application,
) : AppContainer {
    override val appContext: Context = application.applicationContext
    private val initialized = AtomicBoolean(false)
    private val onScheduledTasksChangedRef = AtomicReference<((List<ScheduledTask>) -> Unit)?>(null)

    override val preferences: AppPreferencesRepository = AppPreferencesRepository(appContext)
    override val foregroundTracker: AppForegroundTracker = AppForegroundTracker()
    override val systemNavigator: SystemSettingsNavigator = SystemSettingsNavigator(appContext)
    override val accessibilityBridge: AccessibilityBridge = AccessibilityBridge()
    override val voiceReadAloud: VoiceReadAloudController = VoiceReadAloudController(appContext)

    override val adb: AdbController = AdbController(
        context = appContext,
        accessibilityBridge = accessibilityBridge,
        controlModeFlow = preferences.appControlMode,
        showCursorProvider = { preferences.showCursorOverlay.value },
    )

    override val controlRouter: DeviceControlRouter
        get() = adb.controlRouter

    private val scheduledTaskStore = ScheduledTaskStore(
        context = appContext,
        onChanged = { tasks -> onScheduledTasksChangedRef.get()?.invoke(tasks) },
    )

    private val taskCapabilities = AndroidTaskCapabilities(
        context = appContext,
        displayPort = controlRouter,
        scheduledTaskRepository = scheduledTaskStore,
        onRememberPreference = { rawNote -> memoryRepository.rememberFromAgent(rawNote) },
    )

    private val modelCredentialStorage = AndroidModelCredentialStorage(
        ModelCredentialStore(appContext, debugBuild = BuildConfig.DEBUG),
    )

    private val defaultModelSeeder = BuildDefaultModelSeeder(
        seedStorage = SharedPreferencesStorage(
            appContext.getSharedPreferences(BuildDefaultModelSeeder.PREFS_NAME, Context.MODE_PRIVATE),
        ),
        modelStorage = modelCredentialStorage,
        config = DefaultModelSeedConfig(
            endpoint = BuildConfig.POCKETRUN_DEFAULT_MODEL_ENDPOINT,
            model = BuildConfig.POCKETRUN_DEFAULT_MODEL_NAME,
            apiKey = BuildConfig.POCKETRUN_DEFAULT_MODEL_API_KEY,
            protocol = BuildConfig.POCKETRUN_DEFAULT_MODEL_PROTOCOL,
            debugBuild = BuildConfig.DEBUG,
        ),
        onWarning = { message -> Log.w(TAG, message) },
    )

    override val modelRepository: ModelConfigRepository = ModelConfigRepository(
        storage = modelCredentialStorage,
        debugBuild = BuildConfig.DEBUG,
        seeder = defaultModelSeeder,
        onBeforeConfigMutation = { chatCoordinator.cancelActiveTurnSync("MODEL_CONFIG_CHANGED") },
    )

    override val memoryRepository: MemoryRepository = MemoryRepository(
        storage = AndroidMemoryStorage(MemoryStore(appContext)),
        onBeforeMemoryMutation = { chatCoordinator.cancelActiveTurnSync("MEMORY_CHANGED") },
    )

    override val workspaceRepository: WorkspaceRepository = WorkspaceRepository(
        storage = AndroidWorkspaceStorage(taskCapabilities),
        documentImporter = AndroidTextDocumentImporter(appContext),
    )

    override val missionRepository: MissionRepository = MissionRepository(
        scheduledTaskStore = scheduledTaskStore,
        inboxStorage = AndroidAgentInboxStorage(AgentInboxStore(appContext)),
        onSyncAlarm = { tasks -> ScheduledTaskScheduler.syncNextAlarm(appContext, tasks) },
    ).also { repo ->
        onScheduledTasksChangedRef.set(repo::onScheduledTasksChanged)
    }

    override val readinessRepository: HostReadinessRepository = HostReadinessRepository(
        controlRouter = controlRouter,
        adapter = taskCapabilities,
        runWithoutActiveTask = { action -> chatCoordinator.withoutActiveTask(action) },
    )

    override val chatCoordinator: ChatSessionCoordinator = ChatSessionCoordinator(
        capabilities = taskCapabilities,
        conversationStore = ConversationStore(appContext),
        modelRepository = modelRepository,
        memoryRepository = memoryRepository,
        workspaceRepository = workspaceRepository,
        missionRepository = missionRepository,
        readinessRepository = readinessRepository,
        preferences = preferences,
        inForeground = foregroundTracker.inForeground,
        foregroundPackageProvider = { accessibilityBridge.state.value.foregroundPackage },
        appStoreHintProvider = { taskCapabilities.findInstalledAppStore() },
        requestNotificationPermission = { activity ->
            systemNavigator.requestChatNotificationPermissionOnce(activity, preferences)
        },
        onCloseCapabilities = { taskCapabilities.close() },
    )

    override val scheduledTaskRunner: ScheduledTaskRunner = ScheduledTaskRunner(
        missionRepository = missionRepository,
        modelRepository = modelRepository,
        chatExecutor = chatCoordinator,
        stopForegroundWhenIdle = { AgentForegroundService.stop(appContext, notifyDone = false) },
    ).also { runner ->
        chatCoordinator.attachScheduledTaskRunner(runner)
    }

    override val liveScreen: LiveVoiceScreenController = LiveVoiceScreenController(
        capturePort = BridgeLiveScreenCapturePort(accessibilityBridge),
        overlayPort = BridgeLiveOverlayPort(accessibilityBridge, preferences.showCaptionOverlay),
        chatTurnPort = CoordinatorLiveChatTurnPort(chatCoordinator),
        voicePort = AndroidLiveVoiceOutputPort(
            context = appContext,
            voiceReadAloud = voiceReadAloud,
            liveVoicePlayback = preferences.liveVoicePlayback,
        ),
        foregroundPort = NoOpLiveForegroundPort,
    )

    override val foregroundNotifications: ForegroundNotificationCoordinator = ForegroundNotificationCoordinator(
        chatRuntime = chatCoordinator.chatRuntime,
        liveState = liveScreen.state,
        inForeground = foregroundTracker.inForeground,
        sink = AndroidForegroundNotificationSink(appContext),
        activeToolHint = chatCoordinator.activeToolHint,
        scheduledContextProvider = { scheduledTaskRunner.currentNotificationContext() },
        hasMicPermission = { ForegroundNotificationCoordinator.hasRecordAudioPermission(appContext) },
    )

    override val agent: PocketRunController = PocketRunController(
        context = appContext,
        chatCoordinator = chatCoordinator,
        modelRepository = modelRepository,
        memoryRepository = memoryRepository,
        workspaceRepository = workspaceRepository,
        missionRepository = missionRepository,
        scheduledTaskRunner = scheduledTaskRunner,
        readinessRepository = readinessRepository,
        preferences = preferences,
        accessibilityBridge = accessibilityBridge,
        systemNavigator = systemNavigator,
        voiceReadAloud = voiceReadAloud,
    )

    override fun initializeProcessComponents() {
        if (!initialized.compareAndSet(false, true)) return
        foregroundTracker.register(application)
        foregroundNotifications.start()
        chatCoordinator.startListeners(controlRouter.deathEvents)
        readinessRepository.startObserving(preferences.appControlMode, accessibilityBridge.state)
    }

    override fun close() {
        runCatching { foregroundNotifications.close() }
        runCatching { liveScreen.close() }
        runCatching { chatCoordinator.close() }
        runCatching { missionRepository.close() }
        runCatching { memoryRepository.close() }
        runCatching { readinessRepository.close() }
        runCatching { adb.close() }
        runCatching { voiceReadAloud.close() }
        runCatching { foregroundTracker.unregister(application) }
    }

    companion object {
        private const val TAG = "PocketRunAppContainer"
    }
}
