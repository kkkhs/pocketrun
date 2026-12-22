package io.github.kkkhs.pocketrun

import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPort
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DualEngineDisplayPortTest {
    private class FakePort(
        var target: DisplayTarget,
        val tag: String,
    ) : TaskHostDisplayPort {
        val calls = mutableListOf<String>()
        var deathCb: ((DisplayTarget) -> Unit)? = null

        override fun snapshot(): DisplayTarget = target
        override fun lastKnownTarget(): DisplayTarget? = target.takeIf { it.backendReady }
        override fun observe(expected: DisplayTarget) = record("observe")
        override fun demoTap(expected: DisplayTarget, x: Int, y: Int) = record("demoTap")
        override fun demoText(expected: DisplayTarget, text: String) = record("demoText")
        override fun openApp(expected: DisplayTarget, packageName: String) = record("openApp:$packageName")
        override fun observeScreen(expected: DisplayTarget) = record("observeScreen")
        override fun appTap(expected: DisplayTarget, x: Int, y: Int) = record("appTap:$x,$y")
        override fun appSwipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) = record("appSwipe")
        override fun appInputText(expected: DisplayTarget, text: String) = record("appInputText:$text")
        override fun appPressKey(expected: DisplayTarget, key: String) = record("appPressKey:$key")
        override fun invalidate(expected: DisplayTarget) { calls += "invalidate" }
        override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) { deathCb = listener }

        private fun record(op: String): ToolResult {
            calls += op
            return ToolResult(mapOf("engine" to tag, "op" to op))
        }
    }

    @Test
    fun autoModePrefersVirtualDisplayWhenReadyElseFallsBackToAccessibility() {
        val virtual = FakePort(DisplayTarget(0, -1, 1000, false), "virtual")
        val a11y = FakePort(DisplayTarget(101, PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID, 1000, true), "a11y")
        var mode = AppControlMode.AUTO
        val composite = CompositeTaskHostDisplayPort(virtual, a11y, { mode })

        // Virtual offline -> auto selects accessibility
        assertEquals("a11y", composite.openApp(composite.snapshot(), "com.android.settings").fields["engine"])
        assertEquals("accessibility", composite.activeEngineName())

        // Virtual comes online -> auto prefers virtual display so main screen stays undisturbed
        virtual.target = DisplayTarget(5, 42, 1000, true)
        assertEquals("virtual_display", composite.activeEngineName())
        assertEquals("virtual", composite.appTap(composite.snapshot(), 100, 200).fields["engine"])

        // Explicit ACCESSIBILITY mode forces accessibility even when virtual is online
        mode = AppControlMode.ACCESSIBILITY
        assertEquals("accessibility", composite.activeEngineName())
        assertEquals("a11y", composite.appTap(composite.snapshot(), 100, 200).fields["engine"])
    }

    @Test
    fun detectsVisionUnsupportedErrorsForGracefulUiTreeFallback() {
        assertTrue(LiveScreenPolicy.shouldFallbackToTextOnly("MODEL_NO_VISION", null))
        assertTrue(LiveScreenPolicy.shouldFallbackToTextOnly("HTTP_400", "This model does not support image_url inputs"))
        assertFalse(LiveScreenPolicy.shouldFallbackToTextOnly("NETWORK_TIMEOUT", "连接超时"))
        assertEquals("正在点击屏幕…", LiveScreenPolicy.formatToolActionStage("app.tap"))
    }
}
