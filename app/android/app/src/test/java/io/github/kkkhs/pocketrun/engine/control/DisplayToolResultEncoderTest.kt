package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DisplayToolResultEncoderTest {
    private val virtualTarget = DisplayTarget(
        displayEpoch = 7L,
        displayId = 3,
        packageUid = 10469,
        backendReady = true,
        engineKind = DisplayEngineKind.VIRTUAL_DISPLAY,
    )
    private val a11yTarget = DisplayTarget(
        displayEpoch = 105L,
        displayId = 0,
        packageUid = 10469,
        backendReady = true,
        engineKind = DisplayEngineKind.ACCESSIBILITY,
    )

    @Test
    fun openAppSchemaIsIdenticalAcrossBackendsAndUsesUnifiedSourceStatus() {
        val virtualConfirmed = DisplayToolResultEncoder.encodeOpenApp(
            source = VirtualDisplayControlBackend.SOURCE_TAG,
            expected = virtualTarget,
            output = OpenAppOutput(
                packageName = "com.android.settings",
                foregroundConfirmed = true,
                observedPackage = "com.android.settings",
                observationMs = 450L,
                screenshotUri = "file:///cache/open.jpg",
            ),
        )
        val a11yConfirmed = DisplayToolResultEncoder.encodeOpenApp(
            source = AccessibilityControlBackend.SOURCE_TAG,
            expected = a11yTarget,
            output = OpenAppOutput(
                packageName = "com.android.settings",
                foregroundConfirmed = true,
                observedPackage = "com.android.settings",
                observationMs = 310L,
                screenshotUri = "file:///cache/a11y.jpg",
            ),
        )
        assertEquals(virtualConfirmed.fields.keys, a11yConfirmed.fields.keys)
        assertEquals("virtual_display", virtualConfirmed.fields["controlMode"])
        assertEquals("accessibility", a11yConfirmed.fields["controlMode"])
        assertEquals("foreground_confirmed", virtualConfirmed.fields["sourceStatus"])
        assertEquals("foreground_confirmed", a11yConfirmed.fields["sourceStatus"])
        assertEquals("app_open", virtualConfirmed.fields["action"])
        assertEquals("app_open", a11yConfirmed.fields["action"])

        // Unconfirmed openApp uniformly encodes sourceStatus = "launch_requested" on both engines
        val virtualUnconfirmed = DisplayToolResultEncoder.encodeOpenApp(
            source = VirtualDisplayControlBackend.SOURCE_TAG,
            expected = virtualTarget,
            output = OpenAppOutput("com.example.app", false, "com.launcher", 1_600L),
        )
        val a11yUnconfirmed = DisplayToolResultEncoder.encodeOpenApp(
            source = AccessibilityControlBackend.SOURCE_TAG,
            expected = a11yTarget,
            output = OpenAppOutput("com.example.app", false, "com.launcher", 2_200L),
        )
        assertEquals("launch_requested", virtualUnconfirmed.fields["sourceStatus"])
        assertEquals("launch_requested", a11yUnconfirmed.fields["sourceStatus"])
        assertFalse(virtualUnconfirmed.fields.containsKey("screenshotUri"))
        assertFalse(a11yUnconfirmed.fields.containsKey("screenshotUri"))
    }

    @Test
    fun observeScreenIncludesControlModeAndOptionalMediaMetadata() {
        val output = ScreenObserveOutput(
            uiTreeStatus = "available",
            topPackage = "com.android.settings",
            elementCount = 12,
            rawNodeCount = 34,
            truncated = false,
            uiElementsText = "[1] \"WLAN\" center=(360,240) [clickable]",
            screenshotUri = "file:///cache/frame.jpg",
            frameTimestampNanos = "987654321",
        )
        val virtualResult = DisplayToolResultEncoder.encodeObserveScreen(
            source = VirtualDisplayControlBackend.SOURCE_TAG,
            expected = virtualTarget,
            output = output,
        )
        val a11yResult = DisplayToolResultEncoder.encodeObserveScreen(
            source = AccessibilityControlBackend.SOURCE_TAG,
            expected = a11yTarget,
            output = output.copy(screenshotUri = null, frameTimestampNanos = null),
        )

        assertEquals("virtual_display", virtualResult.fields["controlMode"])
        assertEquals("3", virtualResult.fields["displayId"])
        assertEquals("7", virtualResult.fields["displayEpoch"])
        assertEquals("app_observe", virtualResult.fields["action"])
        assertEquals("observed", virtualResult.fields["sourceStatus"])
        assertEquals("file:///cache/frame.jpg", virtualResult.fields["screenshotUri"])
        assertEquals("987654321", virtualResult.fields["frameTimestampNanos"])

        assertEquals("accessibility", a11yResult.fields["controlMode"])
        assertEquals("0", a11yResult.fields["displayId"])
        assertEquals("105", a11yResult.fields["displayEpoch"])
        assertEquals("observed", a11yResult.fields["sourceStatus"])
        assertFalse(a11yResult.fields.containsKey("screenshotUri"))
        assertFalse(a11yResult.fields.containsKey("frameTimestampNanos"))
    }

    @Test
    fun inputActionResultsAlignAcrossTapSwipeTextAndKeyOnBothBackends() {
        val vTap = DisplayToolResultEncoder.encodeAppTap(VirtualDisplayControlBackend.SOURCE_TAG, virtualTarget, "file:///t.jpg")
        val aTap = DisplayToolResultEncoder.encodeAppTap(AccessibilityControlBackend.SOURCE_TAG, a11yTarget, "file:///t.jpg")
        assertEquals(vTap.fields.keys, aTap.fields.keys)
        assertEquals("app_tap", vTap.fields["action"])
        assertEquals("virtual_display", vTap.fields["controlMode"])
        assertEquals("accessibility", aTap.fields["controlMode"])
        assertEquals("accepted", vTap.fields["sourceStatus"])

        val vSwipe = DisplayToolResultEncoder.encodeAppSwipe(VirtualDisplayControlBackend.SOURCE_TAG, virtualTarget)
        val aSwipe = DisplayToolResultEncoder.encodeAppSwipe(AccessibilityControlBackend.SOURCE_TAG, a11yTarget)
        assertEquals(vSwipe.fields.keys, aSwipe.fields.keys)
        assertEquals("app_swipe", vSwipe.fields["action"])

        val vText = DisplayToolResultEncoder.encodeAppInputText(VirtualDisplayControlBackend.SOURCE_TAG, virtualTarget)
        val aText = DisplayToolResultEncoder.encodeAppInputText(AccessibilityControlBackend.SOURCE_TAG, a11yTarget)
        assertEquals(vText.fields.keys, aText.fields.keys)
        assertEquals("app_input_text", vText.fields["action"])

        val vKey = DisplayToolResultEncoder.encodeAppPressKey(VirtualDisplayControlBackend.SOURCE_TAG, virtualTarget, " back ")
        val aKey = DisplayToolResultEncoder.encodeAppPressKey(AccessibilityControlBackend.SOURCE_TAG, a11yTarget, "back")
        assertEquals(vKey.fields.keys, aKey.fields.keys)
        assertEquals("app_press_key", vKey.fields["action"])
        assertEquals("BACK", vKey.fields["key"])
        assertEquals("BACK", aKey.fields["key"])
    }
}
