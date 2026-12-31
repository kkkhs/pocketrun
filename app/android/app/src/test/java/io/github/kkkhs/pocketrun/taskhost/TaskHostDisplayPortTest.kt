package io.github.kkkhs.pocketrun.taskhost

import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.engine.control.DeviceControlRouter
import java.io.Closeable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TaskHostDisplayPortTest {
    @Test
    fun deathAndRouterClosePublishExactOldTargetToFlowAndListener() = runTest {
        val virtual = RecordingPort()
        val a11y = InactivePort()
        val router = DeviceControlRouter(virtual, a11y, MutableStateFlow(AppControlMode.AUTO), { 10469 })
        val flowDeaths = mutableListOf<DisplayTarget>()
        val listenerDeaths = mutableListOf<DisplayTarget>()
        router.setDeathListener(listenerDeaths::add)
        val collector = launch { router.deathEvents.collect { flowDeaths += it } }
        testScheduler.runCurrent()

        virtual.emitDeath()
        testScheduler.runCurrent()
        assertEquals(listOf(virtual.target), listenerDeaths)
        assertEquals(listOf(virtual.target), flowDeaths)

        router.close()
        testScheduler.runCurrent()
        assertEquals(listOf(virtual.target, virtual.target), listenerDeaths)
        assertEquals(listOf(virtual.target, virtual.target), flowDeaths)
        assertEquals(1, virtual.closes)
        collector.cancel()
        assertThrows(IllegalStateException::class.java) { router.snapshot() }
    }

    @Test
    fun queuedBackendDeathBeforeCloseReplaysLastKnownTarget() = runTest {
        val virtual = RecordingPort(snapshotFails = true)
        val router = DeviceControlRouter(virtual, InactivePort(), MutableStateFlow(AppControlMode.AUTO), { 10469 })
        val deaths = mutableListOf<DisplayTarget>()
        val collector = launch { router.deathEvents.collect { deaths += it } }
        testScheduler.runCurrent()

        router.close()
        testScheduler.runCurrent()
        assertEquals(listOf(virtual.target), deaths)
        // A late callback from the closed child port is ignored without losing invalidation.
        virtual.emitDeath()
        testScheduler.runCurrent()
        assertEquals(listOf(virtual.target), deaths)
        collector.cancel()
    }

    @Test
    fun closeStillPublishesOldTargetWhenChildPortCloseFails() = runTest {
        val virtual = RecordingPort(failClose = true)
        val router = DeviceControlRouter(virtual, InactivePort(), MutableStateFlow(AppControlMode.AUTO), { 10469 })
        val deaths = mutableListOf<DisplayTarget>()
        val collector = launch { router.deathEvents.collect { deaths += it } }
        testScheduler.runCurrent()

        try {
            router.close()
        } catch (_: IllegalStateException) {
            // expected
        }
        testScheduler.runCurrent()
        assertEquals(listOf(virtual.target), deaths)
        collector.cancel()
        assertThrows(IllegalStateException::class.java) { router.snapshot() }
    }

    @Test
    fun detachedListenerCannotReceiveOldOrFutureCallbacks() {
        val virtual = RecordingPort()
        val router = DeviceControlRouter(virtual, InactivePort(), MutableStateFlow(AppControlMode.AUTO), { 10469 })
        var callbacks = 0
        router.setDeathListener { callbacks++ }
        router.setDeathListener(null)
        virtual.emitDeath()
        router.close()
        assertEquals(0, callbacks)
    }

    private class RecordingPort(
        private val failClose: Boolean = false,
        private val snapshotFails: Boolean = false,
    ) : TaskHostDisplayPort, Closeable {
        val target = DisplayTarget(7L, 11, 10469, true, DisplayEngineKind.VIRTUAL_DISPLAY)
        private var listener: ((DisplayTarget) -> Unit)? = null
        var closes = 0

        override fun snapshot() = if (snapshotFails) throw IllegalStateException("backend already dead") else target
        override fun lastKnownTarget() = target
        override fun observe(expected: DisplayTarget) = ToolResult(emptyMap())
        override fun demoTap(expected: DisplayTarget, x: Int, y: Int) = ToolResult(emptyMap())
        override fun demoText(expected: DisplayTarget, text: String) = ToolResult(emptyMap())
        override fun invalidate(expected: DisplayTarget) = Unit
        override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) { this.listener = listener }
        fun emitDeath() { listener?.invoke(target) }
        override fun close() {
            closes++
            if (failClose) throw IllegalStateException("injected port close failure")
        }
    }

    private class InactivePort : TaskHostDisplayPort {
        private val inactive = DisplayTarget(0L, -1, 10469, false, DisplayEngineKind.NONE)
        override fun snapshot() = inactive
        override fun lastKnownTarget(): DisplayTarget? = null
        override fun observe(expected: DisplayTarget) = ToolResult(emptyMap())
        override fun demoTap(expected: DisplayTarget, x: Int, y: Int) = ToolResult(emptyMap())
        override fun demoText(expected: DisplayTarget, text: String) = ToolResult(emptyMap())
        override fun invalidate(expected: DisplayTarget) = Unit
        override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) = Unit
    }
}
