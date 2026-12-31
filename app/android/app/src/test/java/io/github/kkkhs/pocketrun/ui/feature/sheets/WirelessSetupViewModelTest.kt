package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.app.Activity
import io.github.kkkhs.pocketrun.AdbDiscoveryUiSnapshot
import io.github.kkkhs.pocketrun.AdbOperationException
import io.github.kkkhs.pocketrun.AdbStatusSnapshot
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
class WirelessSetupViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeWirelessAdbGateway : WirelessAdbGateway {
        var discovery = AdbDiscoveryUiSnapshot()
        var backendInfo = PrivilegedBackendController.Info(running = false, uid = -1, pid = -1, reply = "")
        var status = AdbStatusSnapshot()
        var startDiscoveryCalls = 0
        var stopDiscoveryCalls = 0
        var pairAutoCalls = mutableListOf<String>()
        var manualPairCalls = mutableListOf<Pair<Int, String>>()
        var connectCalls = mutableListOf<Int>()
        var connectAutoAttempts = 0
        var connectAutoFailuresBeforeSuccess = 0
        var connectAutoError: Throwable? = null
        var startBackendCalls = 0
        var createDisplayCalls = 0
        var displayIdToReturn = 42
        var exitSplitScreenViaShellResult = true
        var exitSplitScreenViaShellCalls = 0
        var pairingNotificationResult = true

        override fun startDiscovery() {
            startDiscoveryCalls++
        }

        override fun stopDiscovery() {
            stopDiscoveryCalls++
        }

        override fun getDiscoveryStatus(): AdbDiscoveryUiSnapshot = discovery
        override fun getBackendStatus(): PrivilegedBackendController.Info = backendInfo
        override fun getStatusSnapshot(): AdbStatusSnapshot = status
        override fun startPairingNotification(activity: Activity?): Boolean = pairingNotificationResult

        override suspend fun pair(port: Int, code: String) {
            manualPairCalls += port to code
        }

        override suspend fun pairAuto(code: String) {
            pairAutoCalls += code
        }

        override suspend fun connect(port: Int): Int {
            connectCalls += port
            status = status.copy(connected = true, port = port, uid = 2000)
            return 2000
        }

        override suspend fun connectAuto(): Int {
            connectAutoAttempts++
            connectAutoError?.let { throw it }
            if (connectAutoAttempts <= connectAutoFailuresBeforeSuccess) {
                throw AdbOperationException("E_ADB_OPERATION", "temporary key sync failure")
            }
            status = status.copy(connected = true, port = discovery.connectPort, uid = 2000)
            return 2000
        }

        override suspend fun startBackend(): PrivilegedBackendController.Info {
            startBackendCalls++
            backendInfo = PrivilegedBackendController.Info(running = true, uid = 2000, pid = 999, reply = "ok")
            return backendInfo
        }

        override suspend fun createDemoDisplay(): PrivilegedBackendController.DisplayInfo {
            createDisplayCalls++
            return PrivilegedBackendController.DisplayInfo(active = true, displayId = displayIdToReturn)
        }

        override suspend fun exitSplitScreenToFullscreen(): Boolean {
            exitSplitScreenViaShellCalls++
            return exitSplitScreenViaShellResult
        }
    }

    @Test
    fun autoPairSubmitsOnSixthDigitRetriesConnectAndEmitsReady() = runTest(mainDispatcherRule.testDispatcher) {
        val gateway = FakeWirelessAdbGateway().apply {
            discovery = AdbDiscoveryUiSnapshot(pairingPort = 37123, connectPort = 41234)
            connectAutoFailuresBeforeSuccess = 2
            displayIdToReturn = 77
        }
        var readinessRefreshes = 0
        var fallbackSplitExits = 0
        val vm = WirelessSetupViewModel(
            adbGateway = gateway,
            readinessRefresher = { readinessRefreshes++ },
            openWirelessSettings = { true },
            exitSplitScreenFallback = {
                fallbackSplitExits++
                true
            },
            isInMultiWindow = { true },
            pollIntervalMs = 1_000L,
            discoveryRetryDelayMs = 10L,
            reconnectBaseDelayMs = 20L,
            reconnectStepDelayMs = 10L,
        )

        var readyDisplayId: Int? = null
        val effectJob = launch {
            val effect = vm.effects.first()
            readyDisplayId = (effect as WirelessSetupEffect.Ready).displayId
        }

        vm.onAutoPairCodeChanged("12ab3456")
        advanceUntilIdle()

        assertEquals(listOf("123456"), gateway.pairAutoCalls)
        assertEquals(3, gateway.connectAutoAttempts)
        assertEquals(1, gateway.startBackendCalls)
        assertEquals(1, gateway.createDisplayCalls)
        assertEquals(1, readinessRefreshes)
        assertEquals(1, gateway.exitSplitScreenViaShellCalls)
        assertEquals(0, fallbackSplitExits)
        assertEquals(77, readyDisplayId)
        assertFalse(vm.uiState.value.busy)
        assertEquals("", vm.uiState.value.autoPairCode)
        assertEquals("手机分身已就绪", vm.uiState.value.progress)
        effectJob.cancel()
    }

    @Test
    fun postPairNoConnectServiceEntersAwaitingConnectPortAndAutoReconnectsOnMdnsWakeup() =
        runTest(mainDispatcherRule.testDispatcher) {
            val gateway = FakeWirelessAdbGateway().apply {
                discovery = AdbDiscoveryUiSnapshot(pairingPort = 37123, connectPort = 0)
                connectAutoError = AdbOperationException("E_ADB_NO_CONNECT_SERVICE", "no service")
            }
            val vm = WirelessSetupViewModel(
                adbGateway = gateway,
                readinessRefresher = {},
                openWirelessSettings = { true },
                exitSplitScreenFallback = { false },
                isInMultiWindow = { false },
                pollIntervalMs = 100L,
                discoveryRetryDelayMs = 10L,
                reconnectBaseDelayMs = 10L,
                reconnectStepDelayMs = 10L,
            )

            vm.startDiscoveryObserving()
            runCurrent()
            vm.triggerPairAndConnect("654321")
            advanceTimeBy(80L)
            runCurrent()

            assertTrue(vm.uiState.value.awaitingConnectPort)
            assertNull(vm.uiState.value.error)
            assertNull(vm.uiState.value.progress)

            // Simulate Android 13 wireless debugging toggled OFF -> ON and connectPort appearing
            var readyDisplayId: Int? = null
            val effectJob = launch {
                readyDisplayId = (vm.effects.first() as WirelessSetupEffect.Ready).displayId
            }
            gateway.connectAutoError = null
            gateway.discovery = AdbDiscoveryUiSnapshot(connectPort = 43210)
            advanceTimeBy(150L)
            runCurrent()

            assertEquals(42, readyDisplayId)
            assertFalse(vm.uiState.value.awaitingConnectPort)
            assertEquals(1, gateway.startBackendCalls)
            assertEquals(1, gateway.createDisplayCalls)

            vm.stopDiscoveryObserving()
            assertEquals(1, gateway.startDiscoveryCalls)
            assertEquals(1, gateway.stopDiscoveryCalls)
            effectJob.cancel()
        }

    @Test
    fun validatesManualPairInputsAndFallsBackToActivitySplitScreenExit() =
        runTest(mainDispatcherRule.testDispatcher) {
            val gateway = FakeWirelessAdbGateway().apply {
                exitSplitScreenViaShellResult = false
            }
            var fallbackSplitExits = 0
            val vm = WirelessSetupViewModel(
                adbGateway = gateway,
                readinessRefresher = {},
                openWirelessSettings = { false },
                exitSplitScreenFallback = {
                    fallbackSplitExits++
                    true
                },
                isInMultiWindow = { true },
                discoveryRetryDelayMs = 10L,
                reconnectBaseDelayMs = 10L,
                reconnectStepDelayMs = 10L,
            )

            // Invalid settings launch sets error
            vm.onOpenWirelessSettings()
            assertEquals("无法打开系统设置。", vm.uiState.value.error)

            // Invalid 6-digit code rejected before calling gateway
            vm.triggerPairAndConnect("123")
            assertEquals("请输入 6 位数字配对码。", vm.uiState.value.error)

            // Invalid manual pair rejected
            vm.onPairPortChanged("99999")
            vm.onPairCodeChanged("12")
            vm.triggerManualPair()
            assertEquals("请输入有效配对端口和 6 位数字配对码。", vm.uiState.value.error)

            // Valid manual pair + manual connect port succeeds and triggers split-screen fallback
            vm.onPairPortChanged("38111")
            vm.onPairCodeChanged("112233")
            vm.onConnectPortChanged("41111")
            vm.triggerManualPair()
            advanceUntilIdle()

            assertEquals(listOf(38111 to "112233"), gateway.manualPairCalls)
            assertEquals(listOf(41111), gateway.connectCalls)
            assertEquals(1, gateway.exitSplitScreenViaShellCalls)
            assertEquals(1, fallbackSplitExits)
            assertNotNull(vm.uiState.value.progress)
        }
}
