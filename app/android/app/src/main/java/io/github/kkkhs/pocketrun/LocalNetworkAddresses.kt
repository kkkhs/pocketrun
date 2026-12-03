package io.github.kkkhs.pocketrun

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Local-device network address checks so mDNS wireless ADB discovery and connection fallback
 * can use either loopback (127.0.0.1) or this device's own WLAN IP (e.g. 100.81.x.x),
 * while strictly rejecting any foreign device on the same LAN.
 */
internal object LocalNetworkAddresses {
    private val LOOPBACK_HOSTS = setOf("127.0.0.1", "::1", "localhost")

    fun normalizeHost(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val withoutLeadingSlash = trimmed.removePrefix("/")
        val withoutBrackets = withoutLeadingSlash.removePrefix("[").removeSuffix("]")
        val zoneIndex = withoutBrackets.indexOf('%')
        val clean = if (zoneIndex >= 0) withoutBrackets.substring(0, zoneIndex) else withoutBrackets
        return clean.lowercase()
    }

    fun currentLocalAddressList(): List<String> {
        val addresses = LinkedHashSet<String>()
        addresses += "127.0.0.1"
        addresses += "::1"
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return addresses.toList()
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement() ?: continue
            val isUp = runCatching { iface.isUp }.getOrDefault(false)
            if (!isUp) continue
            val inetAddresses = runCatching { iface.inetAddresses }.getOrNull() ?: continue
            val ipv4 = mutableListOf<String>()
            val ipv6 = mutableListOf<String>()
            while (inetAddresses.hasMoreElements()) {
                val addr = inetAddresses.nextElement() ?: continue
                val normalized = normalizeHost(addr.hostAddress)
                if (normalized.isEmpty()) continue
                if (addr is Inet4Address) ipv4 += normalized else ipv6 += normalized
            }
            addresses.addAll(ipv4)
            addresses.addAll(ipv6)
        }
        return addresses.toList()
    }

    fun currentLocalAddresses(): Set<String> = currentLocalAddressList().toSet()

    fun isLocalDeviceHost(
        host: String?,
        localAddresses: Set<String> = currentLocalAddresses(),
    ): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return false
        if (normalized in LOOPBACK_HOSTS) return true
        return localAddresses.any { normalizeHost(it) == normalized }
    }

    fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) && (part.toIntOrNull() in 0..255)
        }
    }

    /**
     * Ordered local-only candidate hosts for pairing/connecting:
     * 1. Validated own-device discovered host (if provided and local)
     * 2. Loopback 127.0.0.1
     * 3. Own-device non-loopback IPv4 interface addresses
     */
    fun preferredCandidateHosts(
        discoveredHost: String? = null,
        localAddresses: List<String> = currentLocalAddressList(),
    ): List<String> {
        val normalizedSet = localAddresses.map(::normalizeHost).filter(String::isNotEmpty).toSet()
        val ordered = LinkedHashSet<String>()
        val discovered = normalizeHost(discoveredHost)
        if (discovered.isNotEmpty() && isLocalDeviceHost(discovered, normalizedSet)) {
            ordered += discovered
        }
        ordered += "127.0.0.1"
        for (addr in localAddresses) {
            val normalized = normalizeHost(addr)
            if (normalized.isNotEmpty() && normalized !in LOOPBACK_HOSTS && isIpv4Literal(normalized)) {
                ordered += normalized
            }
        }
        return ordered.toList()
    }
}
