package io.github.kkkhs.pocketrun

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdbControllerTest {
    private lateinit var context: Context
    private lateinit var controller: AdbController

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("pocketrun_adb_identity", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        AdbDiscoveryCoordinator.resetForTest()
        controller = AdbController(context)
    }

    @After
    fun tearDown() {
        controller.close()
        AdbDiscoveryCoordinator.resetForTest()
        context.getSharedPreferences("pocketrun_adb_identity", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun pairAndConnectValidateSixDigitCodeAndPortBounds() = runBlocking {
        for (badCode in listOf("", "12345", "1234567", "12ab56")) {
            assertAdbError("E_ADB_INPUT") { controller.pair(37123, badCode) }
            assertAdbError("E_ADB_INPUT") { controller.pairAuto(badCode) }
        }
        for (badPort in listOf(-1, 0, 65536, 99999)) {
            assertAdbError("E_ADB_INPUT") { controller.pair(badPort, "123456") }
            assertAdbError("E_ADB_INPUT") { controller.connect(badPort) }
        }
        assertAdbError("E_ADB_NO_PAIRING_SERVICE") { controller.pairAuto("123456") }
        assertAdbError("E_ADB_INPUT") { controller.injectAppText(1, "") }
        assertAdbError("E_ADB_INPUT") { controller.injectAppKey(1, "NON_EXISTENT_KEY") }
    }

    @Test
    fun getDiscoveryStatusFallsBackToRememberedPortAndPrefersLiveDiscovery() {
        val initial = controller.getDiscoveryStatus()
        assertEquals(0, initial.connectPort)
        assertEquals("", initial.connectHost)

        context.getSharedPreferences("pocketrun_adb_identity", Context.MODE_PRIVATE)
            .edit()
            .putInt("last_connect_port", 38421)
            .commit()

        val remembered = controller.getDiscoveryStatus()
        assertEquals(38421, remembered.connectPort)
        assertEquals("", remembered.connectHost)

        AdbDiscoveryCoordinator.onConnectServiceFound("adb-connect-1", "127.0.0.1", 42917)
        val discovered = controller.getDiscoveryStatus()
        assertEquals(42917, discovered.connectPort)
        assertEquals("127.0.0.1", discovered.connectHost)
    }

    @Test
    fun connectAutoWithoutDiscoveryOrRememberedPortThrowsNoConnectService() = runBlocking {
        assertAdbError("E_ADB_NO_CONNECT_SERVICE") { controller.connectAuto() }
    }

    @Test
    fun concurrentOperationRejectsWithBusyAndDisconnectResetsState() = runBlocking {
        val workerField = AdbController::class.java.getDeclaredField("worker").apply { isAccessible = true }
        val worker = workerField.get(controller) as ExecutorService
        val workerEntered = CountDownLatch(1)
        val releaseWorker = CountDownLatch(1)
        worker.execute {
            workerEntered.countDown()
            releaseWorker.await(5, TimeUnit.SECONDS)
        }
        assertTrue("Worker thread did not start in time", workerEntered.await(5, TimeUnit.SECONDS))

        try {
            val firstAttempt = async(Dispatchers.IO) {
                runCatching { controller.connect(38421) }
            }

            withTimeout(5_000L) {
                controller.status.first { it.busy }
            }
            assertTrue(controller.getStatusSnapshot().busy)

            assertAdbError("E_ADB_BUSY") { controller.connect(38421) }
            assertAdbError("E_ADB_BUSY") { controller.pair(38421, "654321") }
            assertAdbError("E_ADB_BUSY") { controller.stopBackend() }

            controller.disconnect()
            releaseWorker.countDown()

            val firstResult = withTimeout(5_000L) { firstAttempt.await() }
            assertTrue("Cancelled connect should fail", firstResult.isFailure)
            val err = firstResult.exceptionOrNull() as? AdbOperationException
            assertEquals("E_ADB_CANCELLED", err?.code)

            withTimeout(5_000L) {
                controller.status.first { !it.busy && !it.connected }
            }
            val reset = controller.getStatusSnapshot()
            assertFalse(reset.connected)
            assertFalse(reset.busy)
            assertEquals(0, reset.port)
            assertEquals(-1, reset.uid)
        } finally {
            releaseWorker.countDown()
        }
    }

    @Test
    fun closeResetsStatusAndRejectsSubsequentOperations() = runBlocking {
        controller.close()

        val snapshot = controller.getStatusSnapshot()
        assertFalse(snapshot.connected)
        assertFalse(snapshot.busy)
        assertEquals(0, snapshot.port)
        assertEquals(-1, snapshot.uid)

        assertAdbError("E_ADB_UNAVAILABLE") { controller.connect(39100) }
        assertAdbError("E_ADB_UNAVAILABLE") { controller.pair(39100, "123456") }
        assertAdbError("E_ADB_UNAVAILABLE") { controller.stopBackend() }
        assertFalse(controller.exitSplitScreenToFullscreen())
    }

    private suspend fun assertAdbError(expectedCode: String, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected AdbOperationException($expectedCode)")
        } catch (err: AdbOperationException) {
            assertEquals(expectedCode, err.code)
        }
    }
}
