package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.CaptionOverlayCallbacks
import io.github.kkkhs.pocketrun.CaptionOverlayState
import io.github.kkkhs.pocketrun.LaunchConfirmation
import io.github.kkkhs.pocketrun.UiTreeCodec
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Narrow driver contract implemented by [io.github.kkkhs.pocketrun.PocketRunAccessibilityService]
 * so control backends and live-screen controllers can be unit-tested in pure JVM without Android framework classes.
 */
internal interface AccessibilityControlDriver {
    fun activeForegroundPackage(): String
    fun currentScreenSize(): Pair<Int, Int>
    fun captureScreenAttachment(): ChatImageAttachment?
    fun dumpNormalizedUiTree(displayId: Int = DEFAULT_DISPLAY_ID): UiTreeCodec.Tree
    fun tap(virtualX: Int, virtualY: Int, showCursor: Boolean = true): Boolean
    fun swipe(vx1: Int, vy1: Int, vx2: Int, vy2: Int, durationMs: Int, showCursor: Boolean = true): Boolean
    fun inputText(text: String): Boolean
    fun pressKey(key: String): Boolean
    fun openAppAndConfirm(packageName: String, timeoutMs: Long = 2_000L): LaunchConfirmation
    fun updateCaptionOverlay(state: CaptionOverlayState)
    fun setCaptionCallbacks(callbacks: CaptionOverlayCallbacks?)
    fun dismissOverlays()

    companion object {
        const val DEFAULT_DISPLAY_ID = 0
    }
}

/**
 * Instance-scoped bridge holding AccessibilityService lifecycle state, epoch sequencing,
 * overlay state/callback buffering, and disconnect listeners.
 * Replaces the 6 static companion mutable fields previously held on PocketRunAccessibilityService.
 */
internal class AccessibilityBridge(initialEpoch: Long = 100L) {
    private val epochSeq = AtomicLong(initialEpoch)
    private val activeDriver = AtomicReference<AccessibilityControlDriver?>(null)
    private val disconnectListeners = CopyOnWriteArraySet<(Long) -> Unit>()
    private val overlayLock = Any()
    private var pendingCaptionState: CaptionOverlayState? = null
    private var pendingCaptionCallbacks: CaptionOverlayCallbacks? = null

    private val _state = MutableStateFlow(AccessibilityServiceState())
    val state: StateFlow<AccessibilityServiceState> = _state.asStateFlow()

    fun current(): AccessibilityControlDriver? = activeDriver.get()

    fun isConnected(): Boolean {
        val current = _state.value
        return current.connected && activeDriver.get() != null && current.epoch > 0L
    }

    fun attach(driver: AccessibilityControlDriver): Long {
        val epoch = epochSeq.incrementAndGet()
        val (width, height) = runCatching { driver.currentScreenSize() }.getOrDefault(1080 to 2400)
        val foreground = runCatching { driver.activeForegroundPackage() }.getOrDefault("")
        val (callbacks, captionState) = synchronized(overlayLock) {
            pendingCaptionCallbacks to pendingCaptionState
        }
        activeDriver.set(driver)
        _state.value = AccessibilityServiceState(
            connected = true,
            epoch = epoch,
            foregroundPackage = foreground,
            screenWidth = width,
            screenHeight = height,
        )
        runCatching { driver.setCaptionCallbacks(callbacks) }
        captionState?.let { buffered ->
            runCatching { driver.updateCaptionOverlay(buffered) }
        }
        return epoch
    }

    fun onWindowStateChanged(
        driver: AccessibilityControlDriver,
        foregroundPackage: String,
        screenWidth: Int,
        screenHeight: Int,
    ) {
        if (activeDriver.get() !== driver) return
        val cur = _state.value
        if (cur.foregroundPackage != foregroundPackage ||
            cur.screenWidth != screenWidth ||
            cur.screenHeight != screenHeight
        ) {
            _state.value = cur.copy(
                foregroundPackage = foregroundPackage,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
            )
        }
    }

    fun detach(driver: AccessibilityControlDriver) {
        val oldEpoch = _state.value.epoch
        val removed = activeDriver.compareAndSet(driver, null)
        if (removed) {
            _state.value = _state.value.copy(connected = false)
            disconnectListeners.forEach { listener ->
                runCatching { listener(oldEpoch) }
            }
        }
    }

    fun addDisconnectListener(listener: (Long) -> Unit): Closeable {
        disconnectListeners.add(listener)
        return Closeable { disconnectListeners.remove(listener) }
    }

    fun setCaptionCallbacks(callbacks: CaptionOverlayCallbacks?) {
        synchronized(overlayLock) {
            pendingCaptionCallbacks = callbacks
        }
        activeDriver.get()?.let { driver ->
            runCatching { driver.setCaptionCallbacks(callbacks) }
        }
    }

    fun updateCaptionOverlay(state: CaptionOverlayState) {
        synchronized(overlayLock) {
            pendingCaptionState = state
        }
        activeDriver.get()?.let { driver ->
            runCatching { driver.updateCaptionOverlay(state) }
        }
    }

    fun dismissOverlays() {
        synchronized(overlayLock) {
            pendingCaptionState = CaptionOverlayState(visible = false)
        }
        activeDriver.get()?.let { driver ->
            runCatching { driver.dismissOverlays() }
        }
    }

    companion object {
        /**
         * Narrow process bridge connecting PocketRunAccessibilityService to control/live engines
         * prior to Phase 3's AppContainer wiring.
         */
        val processBridge: AccessibilityBridge = AccessibilityBridge()
    }
}
