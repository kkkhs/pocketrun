package io.github.kkkhs.pocketrun

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.control.AccessibilityControlDriver
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal data class AccessibilityServiceState(
    val connected: Boolean = false,
    val epoch: Long = 0L,
    val foregroundPackage: String = "",
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
)

internal data class LaunchConfirmation(
    val launched: Boolean,
    val foregroundConfirmed: Boolean,
    val observedPackage: String,
    val observationMs: Long,
)

/**
 * Pure-Android AccessibilityService enabling zero-ADB live screen reading, overlay-clean screenshots,
 * smooth gestures with visual pointer ripples, floating live captions, and foreground launch verification.
 */
class PocketRunAccessibilityService : AccessibilityService() {
    @Volatile
    private var attachedBridge: AccessibilityBridge? = null
    private val screenshotExecutor = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-A11yShot") }
    private var cursorOverlay: CursorOverlayWindow? = null
    private var captionOverlay: CaptionOverlayWindow? = null

    private val watchLock = Any()
    private var launchWatchPackage: String? = null
    private var launchWatchLatch: CountDownLatch? = null

    private val controlDriver: AccessibilityControlDriver = object : AccessibilityControlDriver {
        override fun activeForegroundPackage(): String = this@PocketRunAccessibilityService.activeForegroundPackage()
        override fun currentScreenSize(): Pair<Int, Int> = this@PocketRunAccessibilityService.currentScreenSize()
        override fun captureScreenAttachment(): ChatImageAttachment? = this@PocketRunAccessibilityService.captureScreenAttachment()
        override fun dumpNormalizedUiTree(displayId: Int): UiTreeCodec.Tree =
            this@PocketRunAccessibilityService.dumpNormalizedUiTree(displayId)
        override fun tap(virtualX: Int, virtualY: Int, showCursor: Boolean): Boolean =
            this@PocketRunAccessibilityService.tap(virtualX, virtualY, showCursor)
        override fun swipe(
            vx1: Int,
            vy1: Int,
            vx2: Int,
            vy2: Int,
            durationMs: Int,
            showCursor: Boolean,
        ): Boolean = this@PocketRunAccessibilityService.swipe(vx1, vy1, vx2, vy2, durationMs, showCursor)
        override fun inputText(text: String): Boolean = this@PocketRunAccessibilityService.inputText(text)
        override fun pressKey(key: String): Boolean = this@PocketRunAccessibilityService.pressKey(key)
        override fun openAppAndConfirm(packageName: String, timeoutMs: Long): LaunchConfirmation =
            this@PocketRunAccessibilityService.openAppAndConfirm(packageName, timeoutMs)
        override fun updateCaptionOverlay(state: CaptionOverlayState) =
            this@PocketRunAccessibilityService.updateCaptionOverlay(state)
        override fun setCaptionCallbacks(callbacks: CaptionOverlayCallbacks?) =
            this@PocketRunAccessibilityService.setCaptionCallbacks(callbacks)
        override fun dismissOverlays() = this@PocketRunAccessibilityService.dismissOverlays()
    }

    private fun resolveBridge(): AccessibilityBridge? =
        attachedBridge ?: (application as? MainApplication)?.container?.accessibilityBridge

    override fun onServiceConnected() {
        super.onServiceConnected()
        cursorOverlay = CursorOverlayWindow(this)
        captionOverlay = CaptionOverlayWindow(this)
        val bridge = (application as? MainApplication)?.container?.accessibilityBridge
        attachedBridge = bridge
        bridge?.attach(controlDriver)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()?.trim().orEmpty()
            if (pkg.isNotEmpty() && pkg != "com.android.systemui") {
                val (w, h) = currentScreenSize()
                resolveBridge()?.onWindowStateChanged(controlDriver, pkg, w, h)
                synchronized(watchLock) {
                    if (launchWatchPackage != null && pkg == launchWatchPackage) {
                        launchWatchLatch?.countDown()
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        // Service interrupted by system; live session stays safely stoppable.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun teardown() {
        runCatching { cursorOverlay?.dismiss() }
        runCatching { captionOverlay?.dismiss() }
        cursorOverlay = null
        captionOverlay = null
        attachedBridge?.detach(controlDriver)
        attachedBridge = null
    }

    internal fun updateCaptionOverlay(state: CaptionOverlayState) {
        captionOverlay?.update(state)
    }

    internal fun setCaptionCallbacks(callbacks: CaptionOverlayCallbacks?) {
        captionOverlay?.setCallbacks(callbacks)
    }

    internal fun dismissOverlays() {
        cursorOverlay?.dismiss()
        captionOverlay?.dismiss()
    }

    internal fun currentScreenSize(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(320) to dm.heightPixels.coerceAtLeast(480)
    }

    internal fun activeForegroundPackage(): String {
        val fromWindows = runCatching { selectTargetWindowRoot(skipSelfIfOtherExists = false) }
            .getOrNull()
            ?.let { root ->
                val pkg = root.packageName?.toString().orEmpty()
                root.safeRecycle()
                pkg
            }
            .orEmpty()
        return fromWindows.ifBlank { resolveBridge()?.state?.value?.foregroundPackage.orEmpty() }
    }

    internal fun captureScreenAttachment(): ChatImageAttachment? =
        captureScreenAttachment(applicationContext)

    /**
     * Captures a clean live screenshot of the underlying app (Android 11+ API 30+)
     * while briefly hiding PocketRun's own accessibility overlays so the vision model never gets obstructed.
     */
    internal fun captureScreenAttachment(context: Context): ChatImageAttachment? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val cursor = cursorOverlay
        val caption = captionOverlay
        cursor?.setHiddenForCapture(true)
        caption?.setHiddenForCapture(true)
        try {
            Thread.sleep(60)
            val latch = CountDownLatch(1)
            val resultRef = AtomicReference<ChatImageAttachment?>(null)
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (hwBitmap != null) {
                                val soft = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap.recycle()
                                if (soft != null) {
                                    try {
                                        resultRef.set(ImageAttachmentStore.importFromBitmap(context, soft, maxEdge = 1080))
                                    } finally {
                                        soft.recycle()
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                            resultRef.set(null)
                        } finally {
                            runCatching { buffer.close() }
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        resultRef.set(null)
                        latch.countDown()
                    }
                },
            )
            latch.await(3_500, TimeUnit.MILLISECONDS)
            return resultRef.get()
        } catch (_: Throwable) {
            return null
        } finally {
            cursor?.setHiddenForCapture(false)
            caption?.setHiddenForCapture(false)
        }
    }

    /**
     * Dumps the active app's Accessibility UI tree normalized to PocketRun's 720x1280 coordinate space,
     * automatically skipping accessibility overlays and IME windows.
     */
    internal fun dumpNormalizedUiTree(displayId: Int = Display.DEFAULT_DISPLAY): UiTreeCodec.Tree {
        val root = selectTargetWindowRoot(skipSelfIfOtherExists = false)
            ?: return UiTreeCodec.Tree(displayId, UiTreeCodec.Status.RootUnavailable, false, emptyList())
        val (screenW, screenH) = currentScreenSize()
        val nodes = ArrayList<UiTreeCodec.Node>(128)
        var truncated = false
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo, parentIdx: Int, depth: Int) {
            if (nodes.size >= UiTreeCodec.MAX_NODES || depth > UiTreeCodec.MAX_DEPTH) {
                truncated = true
                return
            }
            if (!node.isVisibleToUser) return
            node.getBoundsInScreen(rect)
            val vr = ScreenCoordinateMapper.toVirtualRect(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                screenW,
                screenH,
            )
            val myIdx = nodes.size
            nodes += UiTreeCodec.Node(
                parentIndex = parentIdx,
                windowId = node.windowId,
                depth = depth,
                className = node.className?.toString().orEmpty().take(96),
                packageName = node.packageName?.toString().orEmpty().take(96),
                viewId = node.viewIdResourceName.orEmpty().take(96),
                text = node.text?.toString().orEmpty().take(160),
                contentDescription = node.contentDescription?.toString().orEmpty().take(160),
                left = vr.left,
                top = vr.top,
                right = vr.right,
                bottom = vr.bottom,
                clickable = node.isClickable,
                editable = node.isEditable,
                enabled = node.isEnabled,
                focused = node.isFocused,
            )
            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                try {
                    walk(child, myIdx, depth + 1)
                } finally {
                    child.safeRecycle()
                }
            }
        }

        try {
            walk(root, -1, 0)
        } finally {
            root.safeRecycle()
        }
        return UiTreeCodec.Tree(displayId, UiTreeCodec.Status.Available, truncated, nodes)
    }

    internal fun tap(virtualX: Int, virtualY: Int, showCursor: Boolean = true): Boolean {
        val (w, h) = currentScreenSize()
        val pt = ScreenCoordinateMapper.toPhysicalPoint(virtualX, virtualY, w, h)
        if (showCursor) cursorOverlay?.showTap(pt.x, pt.y)
        val path = Path().apply { moveTo(pt.x, pt.y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 65L))
            .build()
        return dispatchGestureBlocking(gesture, timeoutMs = 2_500L)
    }

    internal fun swipe(
        vx1: Int,
        vy1: Int,
        vx2: Int,
        vy2: Int,
        durationMs: Int,
        showCursor: Boolean = true,
    ): Boolean {
        val (w, h) = currentScreenSize()
        val p1 = ScreenCoordinateMapper.toPhysicalPoint(vx1, vy1, w, h)
        val p2 = ScreenCoordinateMapper.toPhysicalPoint(vx2, vy2, w, h)
        val dur = durationMs.coerceIn(120, 1_500)
        if (showCursor) cursorOverlay?.showSwipe(p1.x, p1.y, p2.x, p2.y, dur)
        val path = Path().apply {
            moveTo(p1.x, p1.y)
            lineTo(p2.x, p2.y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, dur.toLong()))
            .build()
        return dispatchGestureBlocking(gesture, timeoutMs = dur.toLong() + 2_500L)
    }

    internal fun inputText(text: String): Boolean {
        val root = selectTargetWindowRoot(skipSelfIfOtherExists = false) ?: return false
        var target: AccessibilityNodeInfo? = null
        try {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?.takeIf { it.isEditable }
                ?: findFirstEditable(root)
            if (target == null) return false
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return true
            }
            // Fallback for custom OEM input fields that ignore ACTION_SET_TEXT: clipboard paste
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("PocketRun", text))
            return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } finally {
            if (target != null && target !== root) target.safeRecycle()
            root.safeRecycle()
        }
    }

    internal fun pressKey(key: String): Boolean {
        return when (key.uppercase()) {
            "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "ENTER" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val root = selectTargetWindowRoot(skipSelfIfOtherExists = false) ?: return false
                    var focused: AccessibilityNodeInfo? = null
                    try {
                        focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
                        focused?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) == true
                    } finally {
                        if (focused != null && focused !== root) focused.safeRecycle()
                        root.safeRecycle()
                    }
                } else {
                    false
                }
            }
            "DEL" -> {
                val root = selectTargetWindowRoot(skipSelfIfOtherExists = false) ?: return false
                var focused: AccessibilityNodeInfo? = null
                try {
                    focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
                    val cur = focused?.text?.toString().orEmpty()
                    if (focused == null || cur.isEmpty()) return false
                    val args = Bundle().apply {
                        putCharSequence(
                            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            cur.dropLast(1),
                        )
                    }
                    focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                } finally {
                    if (focused != null && focused !== root) focused.safeRecycle()
                    root.safeRecycle()
                }
            }
            else -> false
        }
    }

    /**
     * Launches a target package on the main display and actively observes foreground window
     * transitions for up to [timeoutMs], reporting exact launch confirmation diagnostics.
     */
    internal fun openAppAndConfirm(packageName: String, timeoutMs: Long = 2_000L): LaunchConfirmation {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: return LaunchConfirmation(false, false, activeForegroundPackage(), 0L)
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val latch = CountDownLatch(1)
        val started = System.currentTimeMillis()
        synchronized(watchLock) {
            launchWatchPackage = packageName
            launchWatchLatch = latch
        }
        val launched = runCatching {
            startActivity(launchIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            synchronized(watchLock) {
                launchWatchPackage = null
                launchWatchLatch = null
            }
            return LaunchConfirmation(false, false, activeForegroundPackage(), 0L)
        }
        var confirmed = false
        try {
            val deadline = started + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (latch.await(250L, TimeUnit.MILLISECONDS)) {
                    confirmed = true
                    break
                }
                if (activeForegroundPackage() == packageName) {
                    confirmed = true
                    break
                }
            }
        } finally {
            synchronized(watchLock) {
                if (launchWatchLatch === latch) {
                    launchWatchPackage = null
                    launchWatchLatch = null
                }
            }
        }
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(0L)
        val observed = activeForegroundPackage()
        if (!confirmed && observed == packageName) confirmed = true
        return LaunchConfirmation(
            launched = true,
            foregroundConfirmed = confirmed,
            observedPackage = observed,
            observationMs = elapsed,
        )
    }

    private fun dispatchGestureBlocking(gesture: GestureDescription, timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    ok.set(true)
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    ok.set(false)
                    latch.countDown()
                }
            },
            null,
        )
        if (!accepted) return false
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return ok.get()
    }

    private fun selectTargetWindowRoot(skipSelfIfOtherExists: Boolean): AccessibilityNodeInfo? {
        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        val appWindows = allWindows
            .filter {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                    it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER
            }
            .sortedByDescending { it.layer }

        var selfFallback: AccessibilityNodeInfo? = null
        for (win in appWindows) {
            val root = runCatching { win.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            if (skipSelfIfOtherExists && pkg == packageName) {
                if (selfFallback == null) selfFallback = root else root.safeRecycle()
                continue
            }
            selfFallback?.safeRecycle()
            return root
        }
        if (selfFallback != null) return selfFallback
        return runCatching { rootInActiveWindow }.getOrNull()
    }

    private fun findFirstEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 200) {
            val cur = queue.removeFirst()
            visited++
            if (cur.isEditable && cur.isVisibleToUser && cur.isEnabled) {
                queue.forEach { if (it !== root) it.safeRecycle() }
                return cur
            }
            val count = cur.childCount
            for (i in 0 until count) {
                cur.getChild(i)?.let { queue.addLast(it) }
            }
            if (cur !== root) cur.safeRecycle()
        }
        queue.forEach { if (it !== root) it.safeRecycle() }
        return null
    }

    private fun AccessibilityNodeInfo.safeRecycle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            runCatching { recycle() }
        }
    }
}
