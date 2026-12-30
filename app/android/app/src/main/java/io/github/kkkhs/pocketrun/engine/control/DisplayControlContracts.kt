package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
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

internal fun interface SettleSleeper {
    fun sleepMillis(millis: Long)

    companion object {
        val THREAD_SLEEP = SettleSleeper { millis ->
            if (millis > 0L) Thread.sleep(millis)
        }
        val NO_OP = SettleSleeper {}
    }
}

internal data class PostActionSettleMs(
    val tapMs: Long = 300L,
    val swipeMs: Long = 320L,
    val inputTextMs: Long = 260L,
    val pressKeyMs: Long = 300L,
)

internal data class ScreenObserveOutput(
    val uiTreeStatus: String,
    val topPackage: String,
    val elementCount: Int,
    val rawNodeCount: Int,
    val truncated: Boolean,
    val uiElementsText: String,
    val screenshotUri: String? = null,
    val frameTimestampNanos: String? = null,
)

internal data class OpenAppOutput(
    val packageName: String,
    val foregroundConfirmed: Boolean,
    val observedPackage: String,
    val observationMs: Long,
    val screenshotUri: String? = null,
)

internal data class ControlReadiness(
    val activeEngine: DisplayEngineKind,
    val activeTarget: DisplayTarget,
    val virtualDisplayReady: Boolean,
    val virtualDisplayId: Int?,
    val virtualDisplayEpoch: Long?,
    val accessibilityReady: Boolean,
    val accessibilityEpoch: Long?,
)

/**
 * Narrow backend contract implemented separately by VirtualDisplay (UID 2000 typed Binder)
 * and AccessibilityService (zero-ADB live main-screen control).
 */
internal interface DeviceControlBackend : Closeable {
    val engineKind: DisplayEngineKind
    val sourceTag: String
    val settleProfile: PostActionSettleMs get() = PostActionSettleMs()

    fun currentSnapshot(): DisplayTarget
    fun subscribeDeath(onDeath: (DisplayTarget) -> Unit): Closeable

    fun openApp(expected: DisplayTarget, packageName: String): OpenAppOutput
    fun observeScreen(expected: DisplayTarget): ScreenObserveOutput
    fun tap(expected: DisplayTarget, x: Int, y: Int): String?
    fun swipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): String?
    fun inputText(expected: DisplayTarget, text: String): String?
    fun pressKey(expected: DisplayTarget, key: String): String?

    /** Optional post-settle preview frame hook invoked after [SettleSleeper] finishes settling. */
    fun captureActionPreview(expected: DisplayTarget): String? = null

    // Legacy Demo-specific hooks (implemented by VirtualDisplayControlBackend)
    fun observeLegacyDemo(expected: DisplayTarget): ToolResult =
        throw UnsupportedOperationException("Legacy observe unavailable on $engineKind")
    fun observeDemo(expected: DisplayTarget): DemoObservation =
        throw UnsupportedOperationException("Demo observation unavailable on $engineKind")
    fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult =
        throw UnsupportedOperationException("Demo tap unavailable on $engineKind")
    fun demoText(expected: DisplayTarget, text: String): ToolResult =
        throw UnsupportedOperationException("Demo text unavailable on $engineKind")
    fun invalidate(expected: DisplayTarget) = Unit
}
