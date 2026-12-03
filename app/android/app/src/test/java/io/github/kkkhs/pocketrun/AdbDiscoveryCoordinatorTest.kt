package io.github.kkkhs.pocketrun

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AdbDiscoveryCoordinatorTest {
    @Before
    fun setUp() {
        AdbDiscoveryCoordinator.resetForTest()
    }

    @After
    fun tearDown() {
        AdbDiscoveryCoordinator.resetForTest()
    }

    @Test
    fun tracksPairingAndConnectEndpointsAndClearsOnServiceLost() {
        AdbDiscoveryCoordinator.setPairingServiceActive(true)
        assertEquals("searching", AdbDiscoveryCoordinator.snapshot().pairingState)
        assertTrue(AdbDiscoveryCoordinator.snapshot().pairingServiceActive)

        AdbDiscoveryCoordinator.onPairingServiceFound("pair-1", "100.81.118.32", 41521)
        AdbDiscoveryCoordinator.onConnectServiceFound("conn-1", "100.81.118.32", 37315)
        val found = AdbDiscoveryCoordinator.snapshot()
        assertEquals("pairing_found", found.pairingState)
        assertEquals(41521, found.pairingPort)
        assertEquals("100.81.118.32", found.pairingHost)
        assertEquals(37315, found.connectPort)
        assertEquals("100.81.118.32", AdbDiscoveryCoordinator.discoveredHostForPort(37315))
        assertEquals("100.81.118.32", AdbDiscoveryCoordinator.discoveredHostForPort(41521))
        assertNull(AdbDiscoveryCoordinator.discoveredHostForPort(55555))

        // Losing a different service name must not clobber the active endpoint.
        AdbDiscoveryCoordinator.onPairingServiceLost("pair-other")
        assertEquals(41521, AdbDiscoveryCoordinator.snapshot().pairingPort)

        AdbDiscoveryCoordinator.onPairingServiceLost("pair-1")
        assertEquals(0, AdbDiscoveryCoordinator.snapshot().pairingPort)
        assertEquals("searching", AdbDiscoveryCoordinator.snapshot().pairingState)

        AdbDiscoveryCoordinator.onConnectServiceLost("conn-1")
        assertEquals(0, AdbDiscoveryCoordinator.snapshot().connectPort)
    }

    @Test
    fun updatesPairingSuccessAndResetsPairingEndpoint() {
        AdbDiscoveryCoordinator.onPairingServiceFound("pair-1", "127.0.0.1", 40001)
        AdbDiscoveryCoordinator.updatePairingResult("paired", "配对成功")
        val snap = AdbDiscoveryCoordinator.snapshot()
        assertEquals("paired", snap.pairingState)
        assertEquals("配对成功", snap.pairingMessage)
        assertEquals(0, snap.pairingPort)
        assertEquals("", snap.pairingHost)
        AdbDiscoveryCoordinator.setPairingServiceActive(false)
        assertFalse(AdbDiscoveryCoordinator.snapshot().pairingServiceActive)
        assertEquals("paired", AdbDiscoveryCoordinator.snapshot().pairingState)
    }
}
