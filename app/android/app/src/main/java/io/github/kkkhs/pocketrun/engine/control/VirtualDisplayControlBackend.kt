package io.github.kkkhs.pocketrun.engine.control

import android.os.Process
import io.github.kkkhs.pocketrun.DisplayInputPolicy
import io.github.kkkhs.pocketrun.PrivilegedBackendController
import io.github.kkkhs.pocketrun.UiTreeCodec
import io.github.kkkhs.pocketrun.UiTreeSummaryFormatter
import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.OwnedDemoObservation
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable
import org.json.JSONObject

/**
 * [DeviceControlBackend] backed by PocketRun's App-owned UID 2000 typed Binder VirtualDisplay.
 * Preserves all existing VirtualDisplay and Demo observation/input behavior without duplicating
 * port lifecycle locking or ToolResult encoding.
 */
internal class VirtualDisplayControlBackend(
    private val backend: PrivilegedBackendController,
    private val packageName: String,
    private val sleeper: SettleSleeper = SettleSleeper.THREAD_SLEEP,
    private val uidProvider: () -> Int = { Process.myUid() },
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : DeviceControlBackend {
    override val engineKind: DisplayEngineKind = DisplayEngineKind.VIRTUAL_DISPLAY
    override val sourceTag: String = SOURCE_TAG
    override val settleProfile: PostActionSettleMs = PostActionSettleMs(
        tapMs = 300L,
        swipeMs = 300L,
        inputTextMs = 250L,
        pressKeyMs = 300L,
    )

    override fun currentSnapshot(): DisplayTarget {
        val current = backend.capabilitySnapshot()
        val ready = current.ready && current.displayId > 0 && current.queryGeneration > 0L
        return DisplayTarget(
            displayEpoch = current.queryGeneration,
            displayId = current.displayId,
            packageUid = uidProvider(),
            backendReady = ready,
            engineKind = if (ready) DisplayEngineKind.VIRTUAL_DISPLAY else DisplayEngineKind.NONE,
        )
    }

    override fun subscribeDeath(onDeath: (DisplayTarget) -> Unit): Closeable =
        backend.addCapabilityDeathListener { event ->
            onDeath(
                DisplayTarget(
                    displayEpoch = event.queryGeneration,
                    displayId = event.displayId,
                    packageUid = uidProvider(),
                    backendReady = true,
                    engineKind = DisplayEngineKind.VIRTUAL_DISPLAY,
                ),
            )
        }

    override fun openApp(expected: DisplayTarget, packageName: String): OpenAppOutput {
        check(backend.launchAppOnDisplay(expected.displayId, packageName, expected.displayEpoch)) {
            "Failed to launch $packageName on virtual display ${expected.displayId}."
        }
        // Wait briefly for cold-starting OEM apps to draw their first layout and confirm foreground package.
        val startedAt = clockMillis()
        var foregroundConfirmed = false
        var observedPackage = ""
        sleeper.sleepMillis(OPEN_INITIAL_SETTLE_MS)
        for (attempt in 0 until OPEN_POLL_ATTEMPTS) {
            val probe = runCatching {
                backend.dumpTypedUiTree(expected.displayId, expected.displayEpoch)
            }.getOrNull()
            if (probe != null && probe.status == UiTreeCodec.Status.Available) {
                val summary = UiTreeSummaryFormatter.format(probe)
                if (summary.topPackage.isNotBlank()) observedPackage = summary.topPackage
                if (summary.topPackage == packageName && summary.elementCount > 0) {
                    foregroundConfirmed = true
                    break
                }
            }
            sleeper.sleepMillis(OPEN_POLL_INTERVAL_MS)
        }
        val observationMs = (clockMillis() - startedAt).coerceAtLeast(0L)
        val preview = runCatching {
            backend.captureTaskHostScreenshot(expected.displayId, expected.displayEpoch)
        }.getOrNull()
        return OpenAppOutput(
            packageName = packageName,
            foregroundConfirmed = foregroundConfirmed,
            observedPackage = observedPackage,
            observationMs = observationMs,
            screenshotUri = preview?.uri,
        )
    }

    override fun observeScreen(expected: DisplayTarget): ScreenObserveOutput {
        val frame = runCatching {
            backend.captureTaskHostScreenshot(expected.displayId, expected.displayEpoch)
        }.getOrNull()
        val tree = backend.dumpTypedUiTree(expected.displayId, expected.displayEpoch)
        val summary = UiTreeSummaryFormatter.format(tree)
        return ScreenObserveOutput(
            uiTreeStatus = tree.status.wire,
            topPackage = summary.topPackage,
            elementCount = summary.elementCount,
            rawNodeCount = summary.rawNodeCount,
            truncated = summary.truncated,
            uiElementsText = summary.text,
            screenshotUri = frame?.uri,
            frameTimestampNanos = frame?.frameTimestampNanos,
        )
    }

    override fun tap(expected: DisplayTarget, x: Int, y: Int): String? {
        check(backend.injectAppTap(expected.displayId, x, y, expected.displayEpoch)) {
            "Backend did not accept app tap at ($x,$y)."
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
        check(backend.injectAppSwipe(expected.displayId, x1, y1, x2, y2, durationMs, expected.displayEpoch)) {
            "Backend did not accept app swipe."
        }
        return null
    }

    override fun inputText(expected: DisplayTarget, text: String): String? {
        check(backend.injectAppText(expected.displayId, text, expected.displayEpoch)) {
            "Backend did not accept app text input (ensure an editable text field is focused)."
        }
        return null
    }

    override fun pressKey(expected: DisplayTarget, key: String): String? {
        val keyCode = checkNotNull(DisplayInputPolicy.ALLOWED_KEYS[key.trim().uppercase()]) {
            "Unsupported key: $key"
        }
        check(backend.injectAppKey(expected.displayId, keyCode, expected.displayEpoch)) {
            "Backend did not accept key $key."
        }
        return null
    }

    override fun captureActionPreview(expected: DisplayTarget): String? =
        runCatching {
            backend.captureTaskHostScreenshot(expected.displayId, expected.displayEpoch)
        }.getOrNull()?.uri

    override fun observeLegacyDemo(expected: DisplayTarget): ToolResult {
        val frame = backend.captureTaskHostScreenshot(expected.displayId, expected.displayEpoch)
        val tree = backend.dumpUiTree(expected.displayId, expected.displayEpoch)
        return ToolResult(
            mapOf(
                "source" to SOURCE_TAG,
                "displayId" to frame.displayId.toString(),
                "displayEpoch" to expected.displayEpoch.toString(),
                "screenshotUri" to frame.uri,
                "frameTimestampNanos" to frame.frameTimestampNanos,
                "uiTreeStatus" to tree.status,
                "uiTreeText" to observedText(tree.json),
                "nodeCount" to tree.nodeCount.toString(),
                "treeTruncated" to tree.truncated.toString(),
            ),
        )
    }

    override fun observeDemo(expected: DisplayTarget): DemoObservation {
        val tree = backend.dumpTypedUiTree(expected.displayId, expected.displayEpoch)
        return OwnedDemoObservation.select(tree, expected, packageName)
    }

    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult {
        check(backend.injectTap(expected.displayId, x, y, expected.displayEpoch)) {
            "Backend did not accept the expected-display input."
        }
        return legacyDemoInputResult(expected, "demo-tap")
    }

    override fun demoText(expected: DisplayTarget, text: String): ToolResult {
        check(backend.injectText(expected.displayId, text, expected.displayEpoch)) {
            "Backend did not accept the expected-display input."
        }
        return legacyDemoInputResult(expected, "demo-text")
    }

    override fun invalidate(expected: DisplayTarget) {
        if (expected.packageUid == uidProvider() && expected.displayId > 0) {
            backend.invalidateQueriesIfCurrent(expected.displayId, expected.displayEpoch)
        }
    }

    override fun close() {
        // PrivilegedBackendController lifecycle is owned by AdbController.
    }

    private fun observedText(json: String): String {
        val nodes = JSONObject(json).getJSONArray("nodes")
        val text = LinkedHashSet<String>()
        for (index in 0 until nodes.length()) {
            val node = nodes.optJSONObject(index) ?: continue
            for (key in arrayOf("text", "contentDescription")) {
                val value = node.optString(key).trim()
                if (value.isNotEmpty()) text.add(value)
            }
            if (text.sumOf { it.length + 3 } >= MAX_TREE_TEXT_CHARS) break
        }
        return text.joinToString(" | ").take(MAX_TREE_TEXT_CHARS)
    }

    private fun legacyDemoInputResult(expected: DisplayTarget, action: String) = ToolResult(
        mapOf(
            "source" to SOURCE_TAG,
            "action" to action,
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "accepted" to "true",
        ),
    )

    companion object {
        const val SOURCE_TAG = "app-owned-typed-binder"
        private const val MAX_TREE_TEXT_CHARS = 8192
        private const val OPEN_INITIAL_SETTLE_MS = 450L
        private const val OPEN_POLL_INTERVAL_MS = 400L
        private const val OPEN_POLL_ATTEMPTS = 4
    }
}
