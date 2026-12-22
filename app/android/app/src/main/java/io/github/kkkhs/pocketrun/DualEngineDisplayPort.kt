package io.github.kkkhs.pocketrun

import android.content.Context
import android.os.Process
import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPort
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable

enum class AppControlMode(val wire: String, val label: String, val description: String) {
    AUTO("auto", "智能优先（推荐）", "已连分身优先用后台分身；未连接时自动无障碍直控"),
    ACCESSIBILITY("accessibility", "无障碍直控（免配对）", "免开发者选项和无线调试，直接看当前屏幕并配合操作指针执行"),
    VIRTUAL_DISPLAY("virtual_display", "后台手机分身（无线 ADB）", "独立后台虚拟屏，操作其他 App 时完全不打断你正在用的主屏");

    companion object {
        fun fromWire(value: String?): AppControlMode =
            entries.firstOrNull { it.wire == value } ?: AUTO
    }
}

/**
 * TaskHostDisplayPort backed by PocketRunAccessibilityService.
 * Uses canonical 720x1280 coordinates mapped transparently to the real display resolution.
 */
internal class AccessibilityTaskHostDisplayPort(
    private val context: Context,
    private val showCursorProvider: () -> Boolean = { true },
    private val captureScreenshotsProvider: () -> Boolean = { true },
) : TaskHostDisplayPort, Closeable {
    private val lock = Any()
    private var deathListener: ((DisplayTarget) -> Unit)? = null
    private var lastTarget: DisplayTarget? = null
    private var closed = false
    private val unregisterDisconnect = PocketRunAccessibilityService.addDisconnectListener { epoch ->
        val target = DisplayTarget(epoch, PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID, Process.myUid(), true)
        val listener = synchronized(lock) {
            if (closed) null else {
                lastTarget = target
                deathListener
            }
        }
        listener?.invoke(target)
    }

    override fun snapshot(): DisplayTarget {
        check(synchronized(lock) { !closed }) { "Accessibility display port is closed." }
        val state = PocketRunAccessibilityService.state.value
        val ready = state.connected && PocketRunAccessibilityService.current() != null && state.epoch > 0L
        val target = DisplayTarget(
            displayEpoch = if (ready) state.epoch else 0L,
            displayId = if (ready) PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID else -1,
            packageUid = Process.myUid(),
            backendReady = ready,
        )
        if (ready) {
            synchronized(lock) { if (!closed) lastTarget = target }
        }
        return target
    }

    override fun lastKnownTarget(): DisplayTarget? = synchronized(lock) { lastTarget }

    override fun observe(expected: DisplayTarget): ToolResult = observeScreen(expected)

    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult = appTap(expected, x, y)

    override fun demoText(expected: DisplayTarget, text: String): ToolResult = appInputText(expected, text)

    override fun openApp(expected: DisplayTarget, packageName: String): ToolResult {
        val service = requireService(expected)
        val confirm = service.openAppAndConfirm(packageName, timeoutMs = 2_200L)
        check(confirm.launched) { "未能启动应用 $packageName，请确认该应用已安装。" }
        val fields = linkedMapOf(
            "source" to "android-accessibility-service",
            "controlMode" to "accessibility",
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "packageName" to packageName,
            "launched" to "true",
            "foregroundConfirmed" to confirm.foregroundConfirmed.toString(),
            "observedPackage" to confirm.observedPackage,
            "observationMs" to confirm.observationMs.toString(),
            "action" to "app_open",
            "sourceStatus" to if (confirm.foregroundConfirmed) "foreground_confirmed" else "launch_requested",
        )
        return ToolResult(fields)
    }

    override fun observeScreen(expected: DisplayTarget): ToolResult {
        val service = requireService(expected)
        val tree = service.dumpNormalizedUiTree(expected.displayId)
        val summary = UiTreeSummaryFormatter.format(tree)
        val screenshot = if (captureScreenshotsProvider()) {
            runCatching { service.captureScreenAttachment(context) }.getOrNull()
        } else {
            null
        }
        val fields = linkedMapOf(
            "source" to "android-accessibility-service",
            "controlMode" to "accessibility",
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "action" to "app_observe",
            "uiTreeStatus" to tree.status.wire,
            "topPackage" to summary.topPackage.ifBlank { service.activeForegroundPackage() },
            "nodeCount" to summary.elementCount.toString(),
            "rawNodeCount" to summary.rawNodeCount.toString(),
            "truncated" to summary.truncated.toString(),
            "uiElements" to summary.text,
            "sourceStatus" to "observed",
        )
        if (screenshot != null) {
            fields["screenshotUri"] = "file://${screenshot.localPath}"
        }
        return ToolResult(fields)
    }

    override fun appTap(expected: DisplayTarget, x: Int, y: Int): ToolResult {
        val service = requireService(expected)
        check(service.tap(x, y, showCursor = showCursorProvider())) {
            "无障碍点击 ($x,$y) 未被系统接受。"
        }
        Thread.sleep(320)
        return actionResult(expected, "app_tap")
    }

    override fun appSwipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): ToolResult {
        val service = requireService(expected)
        check(service.swipe(x1, y1, x2, y2, durationMs, showCursor = showCursorProvider())) {
            "无障碍滑动未被系统接受。"
        }
        Thread.sleep(350)
        return actionResult(expected, "app_swipe")
    }

    override fun appInputText(expected: DisplayTarget, text: String): ToolResult {
        val service = requireService(expected)
        check(service.inputText(text)) {
            "未能输入文字，请先点击选中可编辑的输入框。"
        }
        Thread.sleep(260)
        return actionResult(expected, "app_input_text")
    }

    override fun appPressKey(expected: DisplayTarget, key: String): ToolResult {
        val service = requireService(expected)
        check(service.pressKey(key)) { "无障碍暂不支持或未能触发按键 $key。" }
        Thread.sleep(300)
        return actionResult(expected, "app_press_key", mapOf("key" to key.uppercase()))
    }

    override fun invalidate(expected: DisplayTarget) {
        // Accessibility actions are atomic per gesture; no cached virtual display frame to drop.
    }

    override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) {
        synchronized(lock) { deathListener = listener }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            deathListener = null
        }
        unregisterDisconnect()
    }

    private fun requireService(expected: DisplayTarget): PocketRunAccessibilityService {
        val current = snapshot()
        check(current == expected && expected.backendReady) { "无障碍屏幕服务状态已变化，请确认无障碍开关保持开启。" }
        return checkNotNull(PocketRunAccessibilityService.current()) { "无障碍屏幕服务未连接。" }
    }

    private fun actionResult(
        expected: DisplayTarget,
        action: String,
        extra: Map<String, String> = emptyMap(),
    ): ToolResult {
        val fields = linkedMapOf(
            "source" to "android-accessibility-service",
            "controlMode" to "accessibility",
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "action" to action,
            "sourceStatus" to "accepted",
        )
        fields.putAll(extra)
        return ToolResult(fields)
    }
}

/**
 * Dual-engine TaskHostDisplayPort unifying:
 * 1) AccessibilityService live main-screen control (zero Wireless ADB, instant consumer onboarding)
 * 2) Privileged Wireless ADB background VirtualDisplay (non-intrusive dual-screen power mode)
 *
 * Once a task binds an [expected] DisplayTarget, every subsequent call strictly routes to the
 * matching engine by displayId so no mid-task engine swap can ever happen.
 */
internal class CompositeTaskHostDisplayPort(
    private val virtualPort: TaskHostDisplayPort,
    private val accessibilityPort: TaskHostDisplayPort,
    private val modeProvider: () -> AppControlMode,
    private val accessibilityDisplayId: Int = PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID,
) : TaskHostDisplayPort, Closeable {
    private val lock = Any()
    private var deathListener: ((DisplayTarget) -> Unit)? = null
    private var closed = false

    init {
        virtualPort.setDeathListener { target -> forwardDeath(target) }
        accessibilityPort.setDeathListener { target -> forwardDeath(target) }
    }

    fun activeEngineName(): String {
        val snap = snapshot()
        if (!snap.backendReady) return "none"
        return if (snap.displayId == accessibilityDisplayId) "accessibility" else "virtual_display"
    }

    override fun snapshot(): DisplayTarget {
        val vSnap = runCatching { virtualPort.snapshot() }.getOrNull()
        val aSnap = runCatching { accessibilityPort.snapshot() }.getOrNull()
        val mode = modeProvider()
        return when (mode) {
            AppControlMode.VIRTUAL_DISPLAY -> vSnap ?: unavailable()
            AppControlMode.ACCESSIBILITY -> aSnap ?: unavailable()
            AppControlMode.AUTO -> when {
                vSnap != null && vSnap.backendReady -> vSnap
                aSnap != null && aSnap.backendReady -> aSnap
                else -> vSnap ?: aSnap ?: unavailable()
            }
        }
    }

    override fun lastKnownTarget(): DisplayTarget? {
        return when (modeProvider()) {
            AppControlMode.VIRTUAL_DISPLAY -> virtualPort.lastKnownTarget()
            AppControlMode.ACCESSIBILITY -> accessibilityPort.lastKnownTarget()
            AppControlMode.AUTO -> virtualPort.lastKnownTarget() ?: accessibilityPort.lastKnownTarget()
        }
    }

    private fun portFor(expected: DisplayTarget): TaskHostDisplayPort =
        if (expected.displayId == accessibilityDisplayId) accessibilityPort else virtualPort

    override fun observe(expected: DisplayTarget): ToolResult = portFor(expected).observe(expected)
    override fun observeDemo(expected: DisplayTarget): DemoObservation = portFor(expected).observeDemo(expected)
    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult = portFor(expected).demoTap(expected, x, y)
    override fun demoText(expected: DisplayTarget, text: String): ToolResult = portFor(expected).demoText(expected, text)
    override fun openApp(expected: DisplayTarget, packageName: String): ToolResult = portFor(expected).openApp(expected, packageName)
    override fun observeScreen(expected: DisplayTarget): ToolResult = portFor(expected).observeScreen(expected)
    override fun appTap(expected: DisplayTarget, x: Int, y: Int): ToolResult = portFor(expected).appTap(expected, x, y)
    override fun appSwipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): ToolResult =
        portFor(expected).appSwipe(expected, x1, y1, x2, y2, durationMs)
    override fun appInputText(expected: DisplayTarget, text: String): ToolResult = portFor(expected).appInputText(expected, text)
    override fun appPressKey(expected: DisplayTarget, key: String): ToolResult = portFor(expected).appPressKey(expected, key)
    override fun invalidate(expected: DisplayTarget) = portFor(expected).invalidate(expected)

    override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) {
        synchronized(lock) { deathListener = listener }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            deathListener = null
        }
        runCatching { virtualPort.setDeathListener(null) }
        runCatching { accessibilityPort.setDeathListener(null) }
        runCatching { (virtualPort as? Closeable)?.close() }
        runCatching { (accessibilityPort as? Closeable)?.close() }
    }

    private fun forwardDeath(target: DisplayTarget) {
        val listener = synchronized(lock) { if (closed) null else deathListener }
        listener?.invoke(target)
    }

    private fun unavailable(): DisplayTarget = DisplayTarget(0L, -1, Process.myUid(), backendReady = false)
}
