package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.CaptionOverlayCallbacks
import io.github.kkkhs.pocketrun.CaptionOverlayState
import io.github.kkkhs.pocketrun.LaunchConfirmation
import io.github.kkkhs.pocketrun.UiTreeCodec
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityControlBackendTest {
    private class FakeAccessibilityDriver : AccessibilityControlDriver {
        var foregroundPkg: String = "com.android.settings"
        var screenSize: Pair<Int, Int> = 1080 to 2400
        var screenshot: ChatImageAttachment? = ChatImageAttachment(
            localPath = "/tmp/screen.jpg",
            width = 720,
            height = 1280,
            bytes = 1024,
            base64Data = "AAAA",
            mimeType = "image/jpeg",
        )
        var screenshotThrows: Boolean = false
        var uiTree: UiTreeCodec.Tree = UiTreeCodec.Tree(
            displayId = 0,
            status = UiTreeCodec.Status.Available,
            truncated = false,
            nodes = listOf(
                UiTreeCodec.Node(
                    parentIndex = -1,
                    windowId = 1,
                    depth = 0,
                    className = "android.widget.TextView",
                    packageName = "com.android.settings",
                    viewId = "android:id/title",
                    text = "WLAN",
                    contentDescription = "",
                    left = 20,
                    top = 100,
                    right = 700,
                    bottom = 200,
                    clickable = true,
                    editable = false,
                    enabled = true,
                    focused = false,
                ),
            ),
        )
        var launchConfirmation: LaunchConfirmation = LaunchConfirmation(
            launched = true,
            foregroundConfirmed = true,
            observedPackage = "com.android.settings",
            observationMs = 280L,
        )
        var tapAccepted = true
        var swipeAccepted = true
        var inputAccepted = true
        var pressKeyAccepted = true

        var lastShowCursor: Boolean? = null
        var lastTreeDisplayId: Int? = null
        var lastCaptionState: CaptionOverlayState? = null
        var lastCallbacks: CaptionOverlayCallbacks? = null
        var dismissCount = 0

        override fun activeForegroundPackage(): String = foregroundPkg
        override fun currentScreenSize(): Pair<Int, Int> = screenSize

        override fun captureScreenAttachment(): ChatImageAttachment? {
            if (screenshotThrows) error("screenshot failed")
            return screenshot
        }

        override fun dumpNormalizedUiTree(displayId: Int): UiTreeCodec.Tree {
            lastTreeDisplayId = displayId
            return uiTree
        }

        override fun tap(virtualX: Int, virtualY: Int, showCursor: Boolean): Boolean {
            lastShowCursor = showCursor
            return tapAccepted
        }

        override fun swipe(vx1: Int, vy1: Int, vx2: Int, vy2: Int, durationMs: Int, showCursor: Boolean): Boolean {
            lastShowCursor = showCursor
            return swipeAccepted
        }

        override fun inputText(text: String): Boolean = inputAccepted
        override fun pressKey(key: String): Boolean = pressKeyAccepted
        override fun openAppAndConfirm(packageName: String, timeoutMs: Long): LaunchConfirmation = launchConfirmation
        override fun updateCaptionOverlay(state: CaptionOverlayState) { lastCaptionState = state }
        override fun setCaptionCallbacks(callbacks: CaptionOverlayCallbacks?) { lastCallbacks = callbacks }
        override fun dismissOverlays() { dismissCount++ }
    }

    @Test
    fun snapshotBindsToStandardDefaultDisplayZeroAndPropagatesDisconnect() {
        val bridge = AccessibilityBridge(initialEpoch = 100L)
        val backend = AccessibilityControlBackend(
            bridge = bridge,
            uidProvider = { 10469 },
        )
        val port = BaseDisplayControlPort(backend, SettleSleeper.NO_OP)
        val deaths = mutableListOf<DisplayTarget>()
        port.setDeathListener { deaths += it }

        // Disconnected state
        val offline = port.snapshot()
        assertFalse(offline.backendReady)
        assertEquals(DisplayEngineKind.NONE, offline.engineKind)
        assertEquals(-1, offline.displayId)

        // Buffered caption & callbacks before attach are replayed on attach
        val bufferedCaption = CaptionOverlayState(visible = true, stageLabel = "准备中")
        bridge.updateCaptionOverlay(bufferedCaption)

        val driver = FakeAccessibilityDriver()
        val epoch = bridge.attach(driver)
        assertEquals(101L, epoch)
        assertEquals(bufferedCaption, driver.lastCaptionState)

        val online = port.snapshot()
        assertTrue(online.backendReady)
        assertTrue(online.isActiveTarget())
        assertEquals(DisplayEngineKind.ACCESSIBILITY, online.engineKind)
        assertEquals(0, online.displayId)
        assertEquals(101L, online.displayEpoch)
        assertEquals(10469, online.packageUid)

        // Window change updates bridge state
        bridge.onWindowStateChanged(driver, "com.example.chat", 1200, 2600)
        assertEquals("com.example.chat", bridge.state.value.foregroundPackage)
        assertEquals(1200, bridge.state.value.screenWidth)

        // Detach notifies death with exact prior DisplayTarget (displayId == 0, ACCESSIBILITY)
        bridge.detach(driver)
        assertFalse(bridge.isConnected())
        assertEquals(1, deaths.size)
        assertEquals(online, deaths.single())

        port.close()
    }

    @Test
    fun openAppAndObserveScreenHandleConfirmedUnconfirmedAndScreenshotFallback() {
        val bridge = AccessibilityBridge(initialEpoch = 200L)
        val driver = FakeAccessibilityDriver()
        bridge.attach(driver)

        var captureEnabled = true
        val backend = AccessibilityControlBackend(
            bridge = bridge,
            captureScreenshotsProvider = { captureEnabled },
            uidProvider = { 10469 },
        )
        val port = BaseDisplayControlPort(backend, SettleSleeper.NO_OP)
        val target = port.snapshot()

        // openApp foreground confirmed
        val openConfirmed = port.openApp(target, "com.android.settings")
        assertEquals("android-accessibility-service", openConfirmed.fields["source"])
        assertEquals("accessibility", openConfirmed.fields["controlMode"])
        assertEquals("0", openConfirmed.fields["displayId"])
        assertEquals("foreground_confirmed", openConfirmed.fields["sourceStatus"])

        // openApp unconfirmed -> unified "launch_requested"
        driver.launchConfirmation = LaunchConfirmation(true, false, "com.launcher", 2_200L)
        val openUnconfirmed = port.openApp(target, "com.example.slow")
        assertEquals("launch_requested", openUnconfirmed.fields["sourceStatus"])

        // openApp failed to launch -> throws
        driver.launchConfirmation = LaunchConfirmation(false, false, "com.launcher", 0L)
        assertThrows(IllegalStateException::class.java) { port.openApp(target, "com.missing.app") }

        // observeScreen with screenshot
        val obsWithShot = port.observeScreen(target)
        assertEquals(0, driver.lastTreeDisplayId)
        assertEquals("accessibility", obsWithShot.fields["controlMode"])
        assertEquals("observed", obsWithShot.fields["sourceStatus"])
        assertEquals("file:///tmp/screen.jpg", obsWithShot.fields["screenshotUri"])
        assertEquals("com.android.settings", obsWithShot.fields["topPackage"])

        // observeScreen gracefully degrades when screenshot throws & falls back to activeForegroundPackage
        driver.screenshotThrows = true
        driver.uiTree = UiTreeCodec.Tree(0, UiTreeCodec.Status.RootUnavailable, false, emptyList())
        driver.foregroundPkg = "com.fallback.pkg"
        val obsFallback = port.observeScreen(target)
        assertNull(obsFallback.fields["screenshotUri"])
        assertEquals("com.fallback.pkg", obsFallback.fields["topPackage"])

        // observeScreen with capture disabled skips screenshot
        captureEnabled = false
        driver.screenshotThrows = false
        assertNull(port.observeScreen(target).fields["screenshotUri"])

        port.close()
    }

    @Test
    fun gesturesInputKeyRespectShowCursorFailureBranchesAndTargetMismatch() {
        val bridge = AccessibilityBridge(initialEpoch = 300L)
        val driver = FakeAccessibilityDriver()
        bridge.attach(driver)

        var showCursor = false
        val backend = AccessibilityControlBackend(
            bridge = bridge,
            showCursorProvider = { showCursor },
            uidProvider = { 10469 },
        )
        val port = BaseDisplayControlPort(backend, SettleSleeper.NO_OP)
        val target = port.snapshot()

        val tapRes = port.appTap(target, 360, 640)
        assertEquals("app_tap", tapRes.fields["action"])
        assertEquals("accessibility", tapRes.fields["controlMode"])
        assertEquals("accepted", tapRes.fields["sourceStatus"])
        assertEquals(false, driver.lastShowCursor)

        showCursor = true
        val swipeRes = port.appSwipe(target, 360, 900, 360, 300, 300)
        assertEquals("app_swipe", swipeRes.fields["action"])
        assertEquals(true, driver.lastShowCursor)

        assertEquals("app_input_text", port.appInputText(target, "你好").fields["action"])
        val keyRes = port.appPressKey(target, "home")
        assertEquals("app_press_key", keyRes.fields["action"])
        assertEquals("HOME", keyRes.fields["key"])

        // Rejected gesture / input / key propagate clear failures
        driver.tapAccepted = false
        assertThrows(IllegalStateException::class.java) { port.appTap(target, 10, 20) }
        driver.swipeAccepted = false
        assertThrows(IllegalStateException::class.java) { port.appSwipe(target, 1, 2, 3, 4, 200) }
        driver.inputAccepted = false
        assertThrows(IllegalStateException::class.java) { port.appInputText(target, "text") }
        driver.pressKeyAccepted = false
        assertThrows(IllegalStateException::class.java) { port.appPressKey(target, "BACK") }

        // Target mismatch after disconnect is rejected
        driver.tapAccepted = true
        bridge.detach(driver)
        assertThrows(IllegalStateException::class.java) { port.appTap(target, 10, 20) }

        port.close()
    }
}
