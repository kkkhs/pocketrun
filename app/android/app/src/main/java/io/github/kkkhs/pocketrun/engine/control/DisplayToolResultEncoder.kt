package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.ToolResult

/**
 * Shared ToolResult encoder for both VirtualDisplay and Accessibility control backends.
 * Guarantees 100% schema alignment across source, controlMode, displayId, displayEpoch,
 * action, and sourceStatus fields.
 */
internal object DisplayToolResultEncoder {
    fun encodeOpenApp(
        source: String,
        expected: DisplayTarget,
        output: OpenAppOutput,
    ): ToolResult {
        val fields = linkedMapOf(
            "source" to source,
            "controlMode" to expected.engineKind.wireName,
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "action" to "app_open",
            "packageName" to output.packageName,
            "launched" to "true",
            "foregroundConfirmed" to output.foregroundConfirmed.toString(),
            "observedPackage" to output.observedPackage,
            "observationMs" to output.observationMs.toString(),
            "sourceStatus" to if (output.foregroundConfirmed) "foreground_confirmed" else "launch_requested",
        )
        output.screenshotUri?.takeIf { it.isNotBlank() }?.let { fields["screenshotUri"] = it }
        return ToolResult(fields)
    }

    fun encodeObserveScreen(
        source: String,
        expected: DisplayTarget,
        output: ScreenObserveOutput,
    ): ToolResult {
        val fields = linkedMapOf(
            "source" to source,
            "controlMode" to expected.engineKind.wireName,
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "action" to "app_observe",
            "uiTreeStatus" to output.uiTreeStatus,
            "topPackage" to output.topPackage,
            "nodeCount" to output.elementCount.toString(),
            "rawNodeCount" to output.rawNodeCount.toString(),
            "truncated" to output.truncated.toString(),
            "uiElements" to output.uiElementsText,
            "sourceStatus" to "observed",
        )
        output.screenshotUri?.takeIf { it.isNotBlank() }?.let { fields["screenshotUri"] = it }
        output.frameTimestampNanos?.takeIf { it.isNotBlank() }?.let { fields["frameTimestampNanos"] = it }
        return ToolResult(fields)
    }

    fun encodeAppTap(
        source: String,
        expected: DisplayTarget,
        screenshotUri: String? = null,
    ): ToolResult = encodeAppAction(
        source = source,
        expected = expected,
        action = "app_tap",
        screenshotUri = screenshotUri,
    )

    fun encodeAppSwipe(
        source: String,
        expected: DisplayTarget,
        screenshotUri: String? = null,
    ): ToolResult = encodeAppAction(
        source = source,
        expected = expected,
        action = "app_swipe",
        screenshotUri = screenshotUri,
    )

    fun encodeAppInputText(
        source: String,
        expected: DisplayTarget,
        screenshotUri: String? = null,
    ): ToolResult = encodeAppAction(
        source = source,
        expected = expected,
        action = "app_input_text",
        screenshotUri = screenshotUri,
    )

    fun encodeAppPressKey(
        source: String,
        expected: DisplayTarget,
        key: String,
        screenshotUri: String? = null,
    ): ToolResult = encodeAppAction(
        source = source,
        expected = expected,
        action = "app_press_key",
        extra = mapOf("key" to key.trim().uppercase()),
        screenshotUri = screenshotUri,
    )

    private fun encodeAppAction(
        source: String,
        expected: DisplayTarget,
        action: String,
        extra: Map<String, String> = emptyMap(),
        screenshotUri: String? = null,
    ): ToolResult {
        val fields = linkedMapOf(
            "source" to source,
            "controlMode" to expected.engineKind.wireName,
            "displayId" to expected.displayId.toString(),
            "displayEpoch" to expected.displayEpoch.toString(),
            "action" to action,
            "sourceStatus" to "accepted",
        )
        fields.putAll(extra)
        screenshotUri?.takeIf { it.isNotBlank() }?.let { fields["screenshotUri"] = it }
        return ToolResult(fields)
    }
}
