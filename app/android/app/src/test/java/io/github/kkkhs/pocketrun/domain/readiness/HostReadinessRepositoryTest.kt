package io.github.kkkhs.pocketrun.domain.readiness

import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.engine.control.ControlReadiness
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HostReadinessRepositoryTest {
    @Test
    fun combinesControlReadinessAndLinuxReadinessAndReactsToModeAndAccessibilityChanges() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controlMode = MutableStateFlow(AppControlMode.AUTO)
        val a11yState = MutableStateFlow(AccessibilityServiceState(connected = false))
        var linuxState = LinuxReadinessState(ready = false, rootfsGeneration = null)
        var virtualReady = false

        val repo = HostReadinessRepository(
            controlReadinessProvider = {
                val a11yConnected = a11yState.value.connected
                val activeTarget = when (controlMode.value) {
                    AppControlMode.VIRTUAL_DISPLAY -> if (virtualReady) {
                        DisplayTarget(5L, 12, 1000, true, DisplayEngineKind.VIRTUAL_DISPLAY)
                    } else {
                        DisplayTarget(0L, -1, 1000, false, DisplayEngineKind.NONE)
                    }
                    AppControlMode.ACCESSIBILITY -> if (a11yConnected) {
                        DisplayTarget(101L, 0, 1000, true, DisplayEngineKind.ACCESSIBILITY)
                    } else {
                        DisplayTarget(0L, -1, 1000, false, DisplayEngineKind.NONE)
                    }
                    AppControlMode.AUTO -> when {
                        virtualReady -> DisplayTarget(5L, 12, 1000, true, DisplayEngineKind.VIRTUAL_DISPLAY)
                        a11yConnected -> DisplayTarget(101L, 0, 1000, true, DisplayEngineKind.ACCESSIBILITY)
                        else -> DisplayTarget(0L, -1, 1000, false, DisplayEngineKind.NONE)
                    }
                }
                ControlReadiness(
                    activeEngine = if (activeTarget.isActiveTarget()) activeTarget.engineKind else DisplayEngineKind.NONE,
                    activeTarget = activeTarget,
                    virtualDisplayReady = virtualReady,
                    virtualDisplayId = if (virtualReady) 12 else null,
                    virtualDisplayEpoch = if (virtualReady) 5L else null,
                    accessibilityReady = a11yConnected,
                    accessibilityEpoch = if (a11yConnected) 101L else null,
                )
            },
            linuxStateProvider = { linuxState },
            linuxPreparer = {
                linuxState = LinuxReadinessState(ready = true, rootfsGeneration = "alpine-v2")
                linuxState
            },
            packageUidProvider = { 1000 },
            ioDispatcher = dispatcher,
        )

        repo.startObserving(controlMode, a11yState)
        runCurrent()
        assertFalse(repo.readiness.value.displayReady)
        assertFalse(repo.readiness.value.linuxReady)
        assertEquals(DisplayEngineKind.NONE, repo.readiness.value.activeEngine)

        // Accessibility connects -> readiness reactively flips to ACCESSIBILITY
        a11yState.value = AccessibilityServiceState(connected = true, epoch = 101L)
        runCurrent()
        assertTrue(repo.readiness.value.displayReady)
        assertTrue(repo.readiness.value.accessibilityReady)
        assertFalse(repo.readiness.value.virtualDisplayReady)
        assertEquals(DisplayEngineKind.ACCESSIBILITY, repo.readiness.value.activeEngine)
        assertEquals(0, repo.readiness.value.displayId)

        // Virtual display comes online -> refresh picks VIRTUAL_DISPLAY under AUTO
        virtualReady = true
        val refreshed = repo.refresh()
        assertEquals(DisplayEngineKind.VIRTUAL_DISPLAY, refreshed.activeEngine)
        assertEquals(12, refreshed.virtualDisplayId)
        assertTrue(refreshed.accessibilityReady)

        // Switching mode to ACCESSIBILITY reactively updates active engine while retaining virtualDisplayId
        controlMode.value = AppControlMode.ACCESSIBILITY
        runCurrent()
        assertEquals(DisplayEngineKind.ACCESSIBILITY, repo.readiness.value.activeEngine)
        assertEquals(12, repo.readiness.value.virtualDisplayId)

        // Preparing Linux updates linuxReady and rootfsGeneration
        val afterLinux = repo.prepareLinuxEnvironment()
        assertTrue(afterLinux.linuxReady)
        assertEquals("alpine-v2", afterLinux.rootfsGeneration)

        repo.close()
    }

    @Test
    fun rejectsForeignUidTargetAsNotReady() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val foreignTarget = DisplayTarget(9L, 33, packageUid = 9999, backendReady = true, DisplayEngineKind.VIRTUAL_DISPLAY)
        val repo = HostReadinessRepository(
            controlReadinessProvider = {
                ControlReadiness(
                    activeEngine = DisplayEngineKind.VIRTUAL_DISPLAY,
                    activeTarget = foreignTarget,
                    virtualDisplayReady = true,
                    virtualDisplayId = 33,
                    virtualDisplayEpoch = 9L,
                    accessibilityReady = false,
                    accessibilityEpoch = null,
                )
            },
            linuxStateProvider = { LinuxReadinessState() },
            linuxPreparer = { LinuxReadinessState() },
            packageUidProvider = { 1000 },
            ioDispatcher = dispatcher,
        )

        val snap = repo.refresh()
        assertFalse(snap.displayReady)
        assertEquals(DisplayEngineKind.NONE, snap.activeEngine)
        assertNull(snap.displayId)
        assertNull(snap.displayEpoch)
        repo.close()
    }
}
