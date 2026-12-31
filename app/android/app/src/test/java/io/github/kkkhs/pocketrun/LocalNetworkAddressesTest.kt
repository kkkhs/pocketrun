package io.github.kkkhs.pocketrun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAddressesTest {
    @Test
    fun acceptsLoopbackAndOwnDeviceIpsButRejectsForeignLanHosts() {
        val local = setOf("127.0.0.1", "::1", "100.81.118.32", "fe80::1234%wlan0")
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("127.0.0.1", local))
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("::1", local))
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("100.81.118.32", local))
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("/100.81.118.32", local))
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("fe80::1234%wlan0", local))
        assertTrue(LocalNetworkAddresses.isLocalDeviceHost("[FE80::1234]", local))

        assertFalse(LocalNetworkAddresses.isLocalDeviceHost("100.81.118.99", local))
        assertFalse(LocalNetworkAddresses.isLocalDeviceHost("192.168.1.50", local))
        assertFalse(LocalNetworkAddresses.isLocalDeviceHost("8.8.8.8", local))
        assertFalse(LocalNetworkAddresses.isLocalDeviceHost("", local))
        assertFalse(LocalNetworkAddresses.isLocalDeviceHost(null, local))
    }

    @Test
    fun ordersValidatedDiscoveredHostFirstThenLoopbackThenOwnIpv4() {
        val localList = listOf("127.0.0.1", "::1", "100.81.118.32", "192.168.50.12", "fe80::1")
        assertEquals(
            listOf("100.81.118.32", "127.0.0.1", "192.168.50.12"),
            LocalNetworkAddresses.preferredCandidateHosts("100.81.118.32", localList),
        )
        // Foreign discovered host must never be included.
        assertEquals(
            listOf("127.0.0.1", "100.81.118.32", "192.168.50.12"),
            LocalNetworkAddresses.preferredCandidateHosts("192.168.50.99", localList),
        )
    }
}
