package io.github.kkkhs.pocketrun.di

import android.app.Application
import io.github.kkkhs.pocketrun.AdbController
import io.github.kkkhs.pocketrun.LiveVoiceScreenController
import io.github.kkkhs.pocketrun.PocketRunController
import io.github.kkkhs.pocketrun.VoiceReadAloudController
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import io.github.kkkhs.pocketrun.core.system.AndroidForegroundNotificationSink
import io.github.kkkhs.pocketrun.core.system.ForegroundNotificationCoordinator
import io.github.kkkhs.pocketrun.core.system.SystemSettingsNavigator
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.control.DeviceControlRouter
import io.github.kkkhs.pocketrun.engine.live.AndroidLiveVoiceOutputPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveOverlayPort
import io.github.kkkhs.pocketrun.engine.live.BridgeLiveScreenCapturePort
import io.github.kkkhs.pocketrun.engine.live.ControllerLiveChatTurnPort
import io.github.kkkhs.pocketrun.engine.live.NoOpLiveForegroundPort
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped manual dependency injection contract wiring all infrastructure,
 * control engines, repositories, and coordinators with zero reflection or global singletons.
 */
internal interface AppContainer : Closeable {
    val preferences: AppPreferencesRepository
    val foregroundTracker: AppForegroundTracker
    val systemNavigator: SystemSettingsNavigator
    val accessibilityBridge: AccessibilityBridge
    val voiceReadAloud: VoiceReadAloudController
    val adb: AdbController
    val controlRouter: DeviceControlRouter
    val agent: PocketRunController
    val liveScreen: LiveVoiceScreenController
    val foregroundNotifications: ForegroundNotificationCoordinator

    fun initializeProcessComponents()
}

/**
 * Single-process production implementation of [AppContainer] owned by [io.github.kkkhs.pocketrun.MainApplication].
 */
internal class PocketRunAppContainer(
    private val application: Application,
) : AppContainer {
    private val appContext = application.applicationContext
    private val initialized = AtomicBoolean(false)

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

    override val agent: PocketRunController = PocketRunController(
        context = appContext,
        controlRouter = controlRouter,
        preferences = preferences,
        accessibilityBridge = accessibilityBridge,
        foregroundTracker = foregroundTracker,
        systemNavigator = systemNavigator,
        voiceReadAloud = voiceReadAloud,
    )

    override val liveScreen: LiveVoiceScreenController = LiveVoiceScreenController(
        capturePort = BridgeLiveScreenCapturePort(accessibilityBridge),
        overlayPort = BridgeLiveOverlayPort(accessibilityBridge, preferences.showCaptionOverlay),
        chatTurnPort = ControllerLiveChatTurnPort(agent),
        voicePort = AndroidLiveVoiceOutputPort(
            context = appContext,
            voiceReadAloud = voiceReadAloud,
            liveVoicePlayback = preferences.liveVoicePlayback,
        ),
        foregroundPort = NoOpLiveForegroundPort,
    )

    override val foregroundNotifications: ForegroundNotificationCoordinator = ForegroundNotificationCoordinator(
        chatRuntime = agent.chatRuntime,
        liveState = liveScreen.state,
        inForeground = foregroundTracker.inForeground,
        sink = AndroidForegroundNotificationSink(appContext),
        activeToolHint = agent.activeToolHint,
        scheduledContextProvider = { agent.scheduledNotificationContext() },
        hasMicPermission = { ForegroundNotificationCoordinator.hasRecordAudioPermission(appContext) },
    )

    override fun initializeProcessComponents() {
        if (!initialized.compareAndSet(false, true)) return
        foregroundTracker.register(application)
        foregroundNotifications.start()
        agent.startControlRouterListeners()
    }

    override fun close() {
        runCatching { foregroundNotifications.close() }
        runCatching { liveScreen.close() }
        runCatching { agent.close() }
        runCatching { adb.close() }
        runCatching { voiceReadAloud.close() }
        runCatching { foregroundTracker.unregister(application) }
    }
}
