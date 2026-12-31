package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPort
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlRouterTest {
    private class FakePort(
        var target: DisplayTarget,
        val tag: String,
    ) : TaskHostDisplayPort, Closeable {
        val calls = mutableListOf<String>()
        var deathCb: ((DisplayTarget) -> Unit)? = null
        var closed = false

        override fun snapshot(): DisplayTarget = target
        override fun lastKnownTarget(): DisplayTarget? = target.takeIf { it.isActiveTarget() }
        override fun observe(expected: DisplayTarget) = record("observe")
        override fun demoTap(expected: DisplayTarget, x: Int, y: Int) = record("demoTap:$x,$y")
        override fun demoText(expected: DisplayTarget, text: String) = record("demoText:$text")
        override fun openApp(expected: DisplayTarget, packageName: String) = record("openApp:$packageName")
        override fun observeScreen(expected: DisplayTarget) = record("observeScreen")
        override fun appTap(expected: DisplayTarget, x: Int, y: Int) = record("appTap:$x,$y")
        override fun appSwipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) =
            record("appSwipe:$x1,$y1,$x2,$y2,$durationMs")
        override fun appInputText(expected: DisplayTarget, text: String) = record("appInputText:$text")
        override fun appPressKey(expected: DisplayTarget, key: String) = record("appPressKey:$key")
        override fun invalidate(expected: DisplayTarget) { calls += "invalidate" }
        override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) { deathCb = listener }
        override fun close() { closed = true }

        fun emitDeath(deadTarget: DisplayTarget = target) {
            deathCb?.invoke(deadTarget)
        }

        private fun record(op: String): ToolResult {
            calls += op
            return ToolResult(mapOf("engine" to tag, "op" to op))
        }
    }

    private fun virtualTarget(epoch: Long = 5L, displayId: Int = 42, ready: Boolean = true) = DisplayTarget(
        displayEpoch = if (ready) epoch else 0L,
        displayId = if (ready) displayId else -1,
        packageUid = 1000,
        backendReady = ready,
        engineKind = if (ready) DisplayEngineKind.VIRTUAL_DISPLAY else DisplayEngineKind.NONE,
    )

    private fun a11yTarget(epoch: Long = 101L, ready: Boolean = true) = DisplayTarget(
        displayEpoch = if (ready) epoch else 0L,
        displayId = if (ready) 0 else -1,
        packageUid = 1000,
        backendReady = ready,
        engineKind = if (ready) DisplayEngineKind.ACCESSIBILITY else DisplayEngineKind.NONE,
    )

    @Test
    fun autoModePrefersVirtualDisplayElseFallsBackToAccessibilityAndSupportsExplicitModes() {
        val virtual = FakePort(virtualTarget(ready = false), "virtual")
        val a11y = FakePort(a11yTarget(epoch = 101L, ready = true), "a11y")
        val modeFlow = MutableStateFlow(AppControlMode.AUTO)
        val router = DeviceControlRouter(virtual, a11y, modeFlow, packageUidProvider = { 1000 })

        // Virtual offline -> AUTO selects accessibility (displayId == 0)
        val snap1 = router.snapshot()
        assertEquals(DisplayEngineKind.ACCESSIBILITY, snap1.engineKind)
        assertEquals(0, snap1.displayId)
        assertEquals("accessibility", router.activeEngineName())
        assertEquals("a11y", router.openApp(snap1, "com.android.settings").fields["engine"])

        val readiness1 = router.readinessSnapshot()
        assertEquals(DisplayEngineKind.ACCESSIBILITY, readiness1.activeEngine)
        assertFalse(readiness1.virtualDisplayReady)
        assertNull(readiness1.virtualDisplayId)
        assertTrue(readiness1.accessibilityReady)
        assertEquals(101L, readiness1.accessibilityEpoch)

        // Virtual comes online -> AUTO prefers virtual display while still reporting accessibilityReady=true
        virtual.target = virtualTarget(epoch = 5L, displayId = 42, ready = true)
        val snap2 = router.snapshot()
        assertEquals(DisplayEngineKind.VIRTUAL_DISPLAY, snap2.engineKind)
        assertEquals(42, snap2.displayId)
        assertEquals("virtual_display", router.activeEngineName())
        assertEquals("virtual", router.appTap(snap2, 100, 200).fields["engine"])

        val readiness2 = router.readinessSnapshot()
        assertEquals(DisplayEngineKind.VIRTUAL_DISPLAY, readiness2.activeEngine)
        assertTrue(readiness2.virtualDisplayReady)
        assertEquals(42, readiness2.virtualDisplayId)
        assertTrue(readiness2.accessibilityReady)

        // Explicit ACCESSIBILITY forces accessibility even when virtual is online
        modeFlow.value = AppControlMode.ACCESSIBILITY
        val snap3 = router.snapshot()
        assertEquals(DisplayEngineKind.ACCESSIBILITY, snap3.engineKind)
        assertEquals("a11y", router.appTap(snap3, 120, 220).fields["engine"])
        assertTrue(router.readinessSnapshot().virtualDisplayReady)
        assertEquals(42, router.readinessSnapshot().virtualDisplayId)

        // Explicit VIRTUAL_DISPLAY returns NONE when virtual drops, even if accessibility is online
        modeFlow.value = AppControlMode.VIRTUAL_DISPLAY
        virtual.target = virtualTarget(ready = false)
        val snap4 = router.snapshot()
        assertFalse(snap4.backendReady)
        assertEquals(DisplayEngineKind.NONE, snap4.engineKind)
        assertEquals("none", router.activeEngineName())
        assertTrue(router.readinessSnapshot().accessibilityReady)

        router.close()
    }

    @Test
    fun midTaskModeSwitchNeverCrossRoutesBoundEngine() {
        val virtual = FakePort(virtualTarget(epoch = 9L, displayId = 7, ready = true), "virtual")
        val a11y = FakePort(a11yTarget(epoch = 202L, ready = true), "a11y")
        val modeFlow = MutableStateFlow(AppControlMode.AUTO)
        val router = DeviceControlRouter(virtual, a11y, modeFlow, packageUidProvider = { 1000 })

        // Task binds to VIRTUAL_DISPLAY under AUTO
        val boundVirtual = router.snapshot()
        assertEquals(DisplayEngineKind.VIRTUAL_DISPLAY, boundVirtual.engineKind)

        // User switches settings to ACCESSIBILITY mid-task -> operations bound to virtual stay on virtual
        modeFlow.value = AppControlMode.ACCESSIBILITY
        assertEquals(DisplayEngineKind.ACCESSIBILITY, router.snapshot().engineKind)
        assertEquals("virtual", router.observeScreen(boundVirtual).fields["engine"])
        assertEquals("virtual", router.appSwipe(boundVirtual, 10, 20, 30, 40, 200).fields["engine"])
        assertEquals("virtual", router.appInputText(boundVirtual, "hello").fields["engine"])
        assertEquals("virtual", router.appPressKey(boundVirtual, "BACK").fields["engine"])
        assertTrue(a11y.calls.isEmpty())

        // Bind a new task to ACCESSIBILITY, then switch mode to VIRTUAL_DISPLAY mid-task
        val boundA11y = router.snapshot()
        assertEquals(DisplayEngineKind.ACCESSIBILITY, boundA11y.engineKind)
        modeFlow.value = AppControlMode.VIRTUAL_DISPLAY
        assertEquals("a11y", router.appTap(boundA11y, 50, 60).fields["engine"])
        assertEquals(listOf("appTap:50,60"), a11y.calls)

        // NONE target is strictly rejected
        val unbound = DisplayTarget(0L, -1, 1000, backendReady = false, engineKind = DisplayEngineKind.NONE)
        assertThrows(IllegalStateException::class.java) {
            router.appTap(unbound, 1, 2)
        }

        router.close()
    }

    @Test
    fun aggregatesDeathEventsFromBothPortsToSharedFlowAndLegacyListener() = runTest {
        val virtual = FakePort(virtualTarget(epoch = 8L, displayId = 3, ready = true), "virtual")
        val a11y = FakePort(a11yTarget(epoch = 150L, ready = true), "a11y")
        val router = DeviceControlRouter(virtual, a11y, MutableStateFlow(AppControlMode.AUTO), { 1000 })

        val flowEvents = mutableListOf<DisplayTarget>()
        val listenerEvents = mutableListOf<DisplayTarget>()
        router.setDeathListener { listenerEvents += it }

        val collectJob = launch {
            router.deathEvents.collect { flowEvents += it }
        }
        testScheduler.runCurrent()

        virtual.emitDeath()
        a11y.emitDeath()
        testScheduler.runCurrent()

        assertEquals(listOf(virtual.target, a11y.target), listenerEvents)
        assertEquals(listOf(virtual.target, a11y.target), flowEvents)

        collectJob.cancel()
        router.close()
        assertTrue(virtual.closed)
        assertTrue(a11y.closed)
        assertNull(virtual.deathCb)
        assertNull(a11y.deathCb)

        // Closed router safely reports unavailable readiness and rejects snapshot/operations
        val closedReadiness = router.readinessSnapshot()
        assertEquals(DisplayEngineKind.NONE, closedReadiness.activeEngine)
        assertFalse(closedReadiness.virtualDisplayReady)
        assertFalse(closedReadiness.accessibilityReady)
        assertThrows(IllegalStateException::class.java) { router.snapshot() }
    }
}
