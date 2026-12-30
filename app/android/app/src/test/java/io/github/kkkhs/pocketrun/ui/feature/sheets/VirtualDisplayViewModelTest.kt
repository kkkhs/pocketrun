package io.github.kkkhs.pocketrun.ui.feature.sheets

import io.github.kkkhs.pocketrun.PrivilegedBackendController
import io.github.kkkhs.pocketrun.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VirtualDisplayViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeVirtualDisplayGateway : VirtualDisplayGateway {
        var captureCount = 0
        var captureError: Throwable? = null
        val taps = mutableListOf<Triple<Int, Int, Int>>()
        val swipes = mutableListOf<List<Int>>()
        val keys = mutableListOf<Pair<Int, String>>()
        val texts = mutableListOf<Pair<Int, String>>()
        var released = false

        override suspend fun captureLiveFrame(displayId: Int): VirtualDisplayFrame {
            captureCount++
            captureError?.let { throw it }
            return VirtualDisplayFrame(displayId, 720, 1280, captureCount.toLong(), null)
        }

        override suspend fun injectAppTap(displayId: Int, x: Int, y: Int): Boolean {
            taps += Triple(displayId, x, y)
            return true
        }

        override suspend fun injectAppSwipe(
            displayId: Int,
            x1: Int,
            y1: Int,
            x2: Int,
            y2: Int,
            durationMs: Int,
        ): Boolean {
            swipes += listOf(displayId, x1, y1, x2, y2, durationMs)
            return true
        }

        override suspend fun injectAppText(displayId: Int, text: String): Boolean {
            texts += displayId to text
            return true
        }

        override suspend fun injectAppKey(displayId: Int, key: String): Boolean {
            keys += displayId to key
            return true
        }

        override suspend fun releaseDisplay(): PrivilegedBackendController.DisplayInfo {
            released = true
            return PrivilegedBackendController.DisplayInfo(false, -1)
        }
    }

    @Test
    fun streamsFramesPausesDuringInputAndInjectsTouchSwipeKeyTextAndRelease() =
        runTest(mainDispatcherRule.testDispatcher) {
            val gateway = FakeVirtualDisplayGateway()
            var readinessRefreshes = 0
            val vm = VirtualDisplayViewModel(
                gateway = gateway,
                readinessRefresher = { readinessRefreshes++ },
                activePollIntervalMs = 100L,
                idlePollIntervalMs = 200L,
                postTapRefreshDelayMs = 10L,
                postActionRefreshDelayMs = 10L,
            )

            vm.bindDisplay(displayId = 9, isAgentActive = false)
            runCurrent()
            assertEquals(1, gateway.captureCount)
            assertEquals(9, vm.uiState.value.liveFrame?.displayId)

            // Opening input pauses background frame polling
            vm.onToggleInput()
            assertTrue(vm.uiState.value.inputOpen)
            advanceTimeBy(450L)
            runCurrent()
            assertEquals(1, gateway.captureCount)

            // Sending text injects, closes input, clears draft, and refreshes frame
            vm.onTextChanged("  hello world  ")
            vm.onSendText(9)
            advanceTimeBy(20L)
            runCurrent()
            assertEquals(listOf(9 to "hello world"), gateway.texts)
            assertFalse(vm.uiState.value.inputOpen)
            assertEquals("", vm.uiState.value.textToSend)
            assertTrue(gateway.captureCount >= 2)

            // Tap, swipe (short drag ignored, long drag sent), and key press
            vm.onTap(9, 180f, 320f, 360, 640)
            vm.onSwipe(9, 10f, 10f, 15f, 15f, 360, 640, 200L) // ignored (< 18px)
            vm.onSwipe(9, 100f, 500f, 100f, 100f, 360, 640, 50L) // duration clamped to 140
            vm.onKeyPress(9, "BACK")
            advanceTimeBy(30L)
            runCurrent()

            assertEquals(listOf(Triple(9, 360, 640)), gateway.taps)
            assertEquals(1, gateway.swipes.size)
            assertEquals(listOf(9, 200, 1000, 200, 200, 140), gateway.swipes.single())
            assertEquals(listOf(9 to "BACK"), gateway.keys)

            // Manual refresh surfaces capture error
            gateway.captureError = IllegalStateException("帧通道断开")
            vm.onManualRefresh(9)
            runCurrent()
            assertEquals("帧通道断开", vm.uiState.value.error)

            // Release emits Released effect and refreshes readiness
            var releasedEffect = false
            val effectJob = launch {
                vm.effects.first()
                releasedEffect = true
            }
            vm.onReleaseDisplay()
            advanceUntilIdle()
            assertTrue(gateway.released)
            assertEquals(1, readinessRefreshes)
            assertTrue(releasedEffect)
            effectJob.cancel()
        }

    @Test
    fun mapsCoordinatesWithinBoundsAndRejectsEmptyBox() {
        assertNull(VirtualDisplayViewModel.mapTouchToVirtual(10f, 10f, 0, 100))
        val mapped = VirtualDisplayViewModel.mapTouchToVirtual(500f, -10f, 200, 400)
        assertNotNull(mapped)
        assertEquals(719 to 0, mapped)
    }
}
