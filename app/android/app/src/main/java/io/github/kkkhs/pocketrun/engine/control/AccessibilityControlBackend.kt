package io.github.kkkhs.pocketrun.engine.control

import android.os.Process
import io.github.kkkhs.pocketrun.UiTreeSummaryFormatter
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable

/**
 * [DeviceControlBackend] backed by [AccessibilityBridge] (zero-ADB live main-screen control).
 * Uses canonical 720x1280 coordinates mapped via ScreenCoordinateMapper inside PocketRunAccessibilityService
 * and binds explicitly to Display.DEFAULT_DISPLAY (0) with [DisplayEngineKind.ACCESSIBILITY].
 */
internal class AccessibilityControlBackend(
    private val bridge: AccessibilityBridge,
    private val showCursorProvider: () -> Boolean = { true },
    private val captureScreenshotsProvider: () -> Boolean = { true },
    private val uidProvider: () -> Int = { Process.myUid() },
) : DeviceControlBackend {
    override val engineKind: DisplayEngineKind = DisplayEngineKind.ACCESSIBILITY
    override val sourceTag: String = SOURCE_TAG
    override val settleProfile: PostActionSettleMs = PostActionSettleMs(
        tapMs = 320L,
        swipeMs = 350L,
        inputTextMs = 260L,
        pressKeyMs = 300L,
    )

    override fun currentSnapshot(): DisplayTarget {
        val state = bridge.state.value
        val ready = state.connected && bridge.current() != null && state.epoch > 0L
        return DisplayTarget(
            displayEpoch = if (ready) state.epoch else 0L,
            displayId = if (ready) AccessibilityControlDriver.DEFAULT_DISPLAY_ID else -1,
            packageUid = uidProvider(),
            backendReady = ready,
            engineKind = if (ready) DisplayEngineKind.ACCESSIBILITY else DisplayEngineKind.NONE,
        )
    }

    override fun subscribeDeath(onDeath: (DisplayTarget) -> Unit): Closeable =
        bridge.addDisconnectListener { epoch ->
            if (epoch > 0L) {
                onDeath(
                    DisplayTarget(
                        displayEpoch = epoch,
                        displayId = AccessibilityControlDriver.DEFAULT_DISPLAY_ID,
                        packageUid = uidProvider(),
                        backendReady = true,
                        engineKind = DisplayEngineKind.ACCESSIBILITY,
                    ),
                )
            }
        }

    override fun openApp(expected: DisplayTarget, packageName: String): OpenAppOutput {
        val driver = requireDriver(expected)
        val confirm = driver.openAppAndConfirm(packageName, timeoutMs = OPEN_CONFIRM_TIMEOUT_MS)
        check(confirm.launched) { "未能启动应用 $packageName，请确认该应用已安装。" }
        return OpenAppOutput(
            packageName = packageName,
            foregroundConfirmed = confirm.foregroundConfirmed,
            observedPackage = confirm.observedPackage,
            observationMs = confirm.observationMs,
        )
    }

    override fun observeScreen(expected: DisplayTarget): ScreenObserveOutput {
        val driver = requireDriver(expected)
        val tree = driver.dumpNormalizedUiTree(expected.displayId)
        val summary = UiTreeSummaryFormatter.format(tree)
        val screenshot = if (captureScreenshotsProvider()) {
            runCatching { driver.captureScreenAttachment() }.getOrNull()
        } else {
            null
        }
        return ScreenObserveOutput(
            uiTreeStatus = tree.status.wire,
            topPackage = summary.topPackage.ifBlank { driver.activeForegroundPackage() },
            elementCount = summary.elementCount,
            rawNodeCount = summary.rawNodeCount,
            truncated = summary.truncated,
            uiElementsText = summary.text,
            screenshotUri = screenshot?.let { "file://${it.localPath}" },
        )
    }

    override fun tap(expected: DisplayTarget, x: Int, y: Int): String? {
        val driver = requireDriver(expected)
        check(driver.tap(x, y, showCursor = showCursorProvider())) {
            "无障碍点击 ($x,$y) 未被系统接受。"
        }
        return null
    }

    override fun swipe(
        expected: DisplayTarget,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): String? {
        val driver = requireDriver(expected)
        check(driver.swipe(x1, y1, x2, y2, durationMs, showCursor = showCursorProvider())) {
            "无障碍滑动未被系统接受。"
        }
        return null
    }

    override fun inputText(expected: DisplayTarget, text: String): String? {
        val driver = requireDriver(expected)
        check(driver.inputText(text)) {
            "未能输入文字，请先点击选中可编辑的输入框。"
        }
        return null
    }

    override fun pressKey(expected: DisplayTarget, key: String): String? {
        val driver = requireDriver(expected)
        check(driver.pressKey(key)) {
            "无障碍暂不支持或未能触发按键 $key。"
        }
        return null
    }

    override fun observeLegacyDemo(expected: DisplayTarget): ToolResult =
        DisplayToolResultEncoder.encodeObserveScreen(sourceTag, expected, observeScreen(expected))

    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult {
        tap(expected, x, y)
        return DisplayToolResultEncoder.encodeAppTap(sourceTag, expected)
    }

    override fun demoText(expected: DisplayTarget, text: String): ToolResult {
        inputText(expected, text)
        return DisplayToolResultEncoder.encodeAppInputText(sourceTag, expected)
    }

    override fun close() {
        // AccessibilityBridge lifecycle is managed externally.
    }

    private fun requireDriver(expected: DisplayTarget): AccessibilityControlDriver {
        val current = currentSnapshot()
        check(
            expected.engineKind == DisplayEngineKind.ACCESSIBILITY &&
                expected.isActiveTarget() &&
                current == expected,
        ) {
            "无障碍屏幕服务状态已变化，请确认无障碍开关保持开启。"
        }
        return checkNotNull(bridge.current()) { "无障碍屏幕服务未连接。" }
    }

    companion object {
        const val SOURCE_TAG = "android-accessibility-service"
        private const val OPEN_CONFIRM_TIMEOUT_MS = 2_200L
    }
}
