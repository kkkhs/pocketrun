package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import java.io.Closeable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseDisplayControlPortTest {
    private class FakeBackend(
        var snapshotValue: DisplayTarget,
    ) : DeviceControlBackend {
        override val engineKind: DisplayEngineKind = DisplayEngineKind.VIRTUAL_DISPLAY
        override val sourceTag: String = "fake-virtual-backend"
        override val settleProfile: PostActionSettleMs = PostActionSettleMs(
            tapMs = 111L,
            swipeMs = 222L,
            inputTextMs = 333L,
            pressKeyMs = 444L,
        )

        val events = mutableListOf<String>()
        var deathCallback: ((DisplayTarget) -> Unit)? = null
        var deathUnsubscribed = false
        var backendClosed = false
        var previewUri: String? = "file:///cache/post-settle.jpg"
        var mutateTargetDuringObserveDemo: (() -> Unit)? = null

        override fun currentSnapshot(): DisplayTarget = snapshotValue

        override fun subscribeDeath(onDeath: (DisplayTarget) -> Unit): Closeable {
            deathCallback = onDeath
            return Closeable {
                deathUnsubscribed = true
                deathCallback = null
            }
        }

        override fun openApp(expected: DisplayTarget, packageName: String): OpenAppOutput {
            events += "openApp:$packageName"
            return OpenAppOutput(packageName, true, packageName, 120L, "file:///open.jpg")
        }

        override fun observeScreen(expected: DisplayTarget): ScreenObserveOutput {
            events += "observeScreen"
            return ScreenObserveOutput("available", "com.demo", 1, 2, false, "[1] demo")
        }

        override fun tap(expected: DisplayTarget, x: Int, y: Int): String? {
            events += "tap:$x,$y"
            return null
        }

        override fun swipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): String? {
            events += "swipe:$x1,$y1->$x2,$y2"
            return null
        }

        override fun inputText(expected: DisplayTarget, text: String): String? {
            events += "inputText:$text"
            return "file:///direct-preview.jpg"
        }

        override fun pressKey(expected: DisplayTarget, key: String): String? {
            events += "pressKey:$key"
            return null
        }

        override fun captureActionPreview(expected: DisplayTarget): String? {
            events += "capturePreview"
            return previewUri
        }

        override fun observeDemo(expected: DisplayTarget): DemoObservation {
            events += "observeDemo"
            mutateTargetDuringObserveDemo?.invoke()
            return DemoObservation(expected, "v", "r", 0, 0, 100, 100, true)
        }

        override fun invalidate(expected: DisplayTarget) {
            events += "invalidate:${expected.displayEpoch}"
        }

        override fun close() {
            backendClosed = true
        }
    }

    private val activeTarget = DisplayTarget(
        displayEpoch = 10L,
        displayId = 2,
        packageUid = 10469,
        backendReady = true,
        engineKind = DisplayEngineKind.VIRTUAL_DISPLAY,
    )

    @Test
    fun invokesInjectableSleeperBeforePreviewCaptureWithZeroRealWait() {
        val backend = FakeBackend(activeTarget)
        val sleeps = mutableListOf<Long>()
        val sleeper = SettleSleeper { ms ->
            sleeps += ms
            backend.events += "sleep:$ms"
        }
        val port = BaseDisplayControlPort(backend, sleeper)

        val tapResult = port.appTap(activeTarget, 100, 200)
        assertEquals("file:///cache/post-settle.jpg", tapResult.fields["screenshotUri"])
        assertEquals("virtual_display", tapResult.fields["controlMode"])
        assertEquals(listOf("tap:100,200", "sleep:111", "capturePreview"), backend.events)

        backend.events.clear()
        val textResult = port.appInputText(activeTarget, "abc")
        // When backend returns a direct preview URI, captureActionPreview is skipped
        assertEquals("file:///direct-preview.jpg", textResult.fields["screenshotUri"])
        assertEquals(listOf("inputText:abc", "sleep:333"), backend.events)

        port.appSwipe(activeTarget, 1, 2, 3, 4, 250)
        port.appPressKey(activeTarget, "back")
        assertEquals(listOf(111L, 333L, 222L, 444L), sleeps)
        port.close()
    }

    @Test
    fun enforcesTargetMatchingEngineKindAndDemoDoubleCheck() {
        val backend = FakeBackend(activeTarget)
        val port = BaseDisplayControlPort(backend, SettleSleeper.NO_OP)

        // Wrong engineKind rejected before touching backend
        val wrongEngine = DisplayTarget(10L, 0, 10469, true, DisplayEngineKind.ACCESSIBILITY)
        assertThrows(IllegalStateException::class.java) { port.observeScreen(wrongEngine) }
        assertTrue(backend.events.isEmpty())

        // Stale epoch rejected
        val staleEpoch = activeTarget.copy(displayEpoch = 9L)
        assertThrows(IllegalStateException::class.java) { port.appTap(staleEpoch, 10, 10) }
        assertTrue(backend.events.isEmpty())

        // observeDemo re-validates target after reading
        backend.mutateTargetDuringObserveDemo = {
            backend.snapshotValue = activeTarget.copy(displayEpoch = 11L)
        }
        assertThrows(IllegalStateException::class.java) { port.observeDemo(activeTarget) }

        port.close()
    }

    @Test
    fun tracksLastKnownTargetForwardsDeathAndEnforcesCloseSemantics() {
        val backend = FakeBackend(activeTarget)
        val port = BaseDisplayControlPort(backend, SettleSleeper.NO_OP)
        val deaths = mutableListOf<DisplayTarget>()
        port.setDeathListener { deaths += it }

        assertNull(port.lastKnownTarget())
        assertEquals(activeTarget, port.snapshot())
        assertEquals(activeTarget, port.lastKnownTarget())

        val newerTarget = activeTarget.copy(displayEpoch = 12L)
        backend.deathCallback?.invoke(newerTarget)
        assertEquals(listOf(newerTarget), deaths)
        assertEquals(newerTarget, port.lastKnownTarget())

        port.invalidate(activeTarget)
        assertTrue(backend.events.contains("invalidate:10"))

        port.close()
        port.close() // idempotent
        assertTrue(backend.deathUnsubscribed)
        assertTrue(backend.backendClosed)
        assertThrows(IllegalStateException::class.java) { port.snapshot() }
        assertThrows(IllegalStateException::class.java) { port.setDeathListener {} }
        // Clearing listener after close remains safe
        port.setDeathListener(null)
    }
}
