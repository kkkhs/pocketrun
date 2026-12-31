package io.github.kkkhs.pocketrun

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import java.net.Inet4Address
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide coordinator for Android wireless debugging mDNS discovery
 * (`_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`) and live pairing notification status.
 * Strictly filters discovered hosts to this device's own local interfaces.
 */
internal object AdbDiscoveryCoordinator {
    const val SERVICE_PAIRING = "_adb-tls-pairing._tcp"
    const val SERVICE_CONNECT = "_adb-tls-connect._tcp"

    data class Snapshot(
        val discovering: Boolean = false,
        val pairingServiceActive: Boolean = false,
        val pairingHost: String = "",
        val pairingPort: Int = 0,
        val connectHost: String = "",
        val connectPort: Int = 0,
        val pairingState: String = "idle",
        val pairingMessage: String = "",
    )

    private val lock = Any()
    private val owners = LinkedHashSet<String>()
    private val listeners = CopyOnWriteArraySet<(Snapshot) -> Unit>()
    private var state = Snapshot()
    private var pairingServiceName: String? = null
    private var connectServiceName: String? = null
    private var activeBrowser: AdbMdnsBrowser? = null

    fun snapshot(): Snapshot = synchronized(lock) { state }

    fun addListener(listener: (Snapshot) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    fun startDiscovery(context: Context, owner: String) {
        val notifySnapshot: Snapshot
        synchronized(lock) {
            val wasEmpty = owners.isEmpty()
            owners += owner
            if (wasEmpty) {
                activeBrowser = AdbMdnsBrowser(context.applicationContext).also { it.start() }
            }
            state = state.copy(discovering = true)
            notifySnapshot = state
        }
        dispatch(notifySnapshot)
    }

    fun stopDiscovery(owner: String) {
        var browserToStop: AdbMdnsBrowser? = null
        val notifySnapshot: Snapshot
        synchronized(lock) {
            owners -= owner
            if (owners.isEmpty()) {
                browserToStop = activeBrowser
                activeBrowser = null
                state = state.copy(discovering = false)
            }
            notifySnapshot = state
        }
        browserToStop?.stop()
        dispatch(notifySnapshot)
    }

    internal fun onPairingServiceFound(serviceName: String, host: String, port: Int) {
        if (port !in 1..65535 || host.isBlank()) return
        val notifySnapshot = synchronized(lock) {
            pairingServiceName = serviceName
            val nextPairingState = if (state.pairingState == "pairing" || state.pairingState == "paired") {
                state.pairingState
            } else {
                "pairing_found"
            }
            val nextMessage = if (nextPairingState == "pairing_found") {
                "已自动发现本机配对端口 $port，直接输入 6 位配对码即可。"
            } else {
                state.pairingMessage
            }
            state = state.copy(
                pairingHost = host,
                pairingPort = port,
                pairingState = nextPairingState,
                pairingMessage = nextMessage,
            )
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun onPairingServiceLost(serviceName: String) {
        val notifySnapshot = synchronized(lock) {
            if (pairingServiceName != null && pairingServiceName != serviceName) return
            pairingServiceName = null
            val nextPairingState = if (state.pairingState == "pairing_found") {
                if (state.pairingServiceActive) "searching" else "idle"
            } else {
                state.pairingState
            }
            val nextMessage = if (nextPairingState == "searching") {
                "请在系统「无线调试」中点击「使用配对码配对设备」，无需离开页面。"
            } else if (nextPairingState == "idle") {
                ""
            } else {
                state.pairingMessage
            }
            state = state.copy(
                pairingHost = "",
                pairingPort = 0,
                pairingState = nextPairingState,
                pairingMessage = nextMessage,
            )
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun onConnectServiceFound(serviceName: String, host: String, port: Int) {
        if (port !in 1..65535 || host.isBlank()) return
        val notifySnapshot = synchronized(lock) {
            connectServiceName = serviceName
            state = state.copy(connectHost = host, connectPort = port)
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun onConnectServiceLost(serviceName: String) {
        val notifySnapshot = synchronized(lock) {
            if (connectServiceName != null && connectServiceName != serviceName) return
            connectServiceName = null
            state = state.copy(connectHost = "", connectPort = 0)
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun setPairingServiceActive(active: Boolean) {
        val notifySnapshot = synchronized(lock) {
            val nextPairingState = when {
                active && state.pairingPort > 0 && state.pairingState != "pairing" -> "pairing_found"
                active && state.pairingState in setOf("idle", "error", "paired") -> "searching"
                !active && state.pairingState == "searching" -> "idle"
                else -> state.pairingState
            }
            val nextMessage = when {
                active && nextPairingState == "searching" ->
                    "正在等待无线调试配对服务，请点击「使用配对码配对设备」。"
                active && nextPairingState == "pairing_found" ->
                    "已自动发现本机配对端口 ${state.pairingPort}，直接输入 6 位配对码即可。"
                !active && nextPairingState == "idle" -> ""
                else -> state.pairingMessage
            }
            state = state.copy(
                pairingServiceActive = active,
                pairingState = nextPairingState,
                pairingMessage = nextMessage,
            )
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun updatePairingResult(pairingState: String, message: String) {
        val notifySnapshot = synchronized(lock) {
            state = state.copy(
                pairingState = pairingState,
                pairingMessage = message,
                pairingHost = if (pairingState == "paired") "" else state.pairingHost,
                pairingPort = if (pairingState == "paired") 0 else state.pairingPort,
            )
            state
        }
        dispatch(notifySnapshot)
    }

    internal fun discoveredHostForPort(port: Int): String? = synchronized(lock) {
        when {
            port == state.connectPort && state.connectHost.isNotBlank() -> state.connectHost
            port == state.pairingPort && state.pairingHost.isNotBlank() -> state.pairingHost
            else -> null
        }
    }

    internal fun resetForTest() {
        val browser = synchronized(lock) {
            owners.clear()
            pairingServiceName = null
            connectServiceName = null
            state = Snapshot()
            val prev = activeBrowser
            activeBrowser = null
            prev
        }
        browser?.stop()
        listeners.clear()
    }

    private fun dispatch(snapshot: Snapshot) {
        for (listener in listeners) {
            runCatching { listener(snapshot) }
        }
    }
}

private class AdbMdnsBrowser(private val appContext: Context) {
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-Nsd") }
    private val watchdog = Executors.newSingleThreadScheduledExecutor { Thread(it, "PocketRun-NsdWatchdog") }
    private val lock = Any()
    private val resolveQueue = ArrayDeque<Pair<String, NsdServiceInfo>>()
    private val activeCallbacks = LinkedHashMap<String, Any>()
    private val activeTiramisuResolves = LinkedHashSet<NsdManager.ResolveListener>()
    private val tiramisuQueue = ArrayDeque<Triple<String, NsdServiceInfo, Int>>()
    private var resolvingLegacy = false
    private var legacyTimeout: ScheduledFuture<*>? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null
    @Volatile private var stopped = false

    fun start() {
        val manager = nsd ?: return
        runCatching {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("pocketrun_adb_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        pairingListener = makeDiscoveryListener(AdbDiscoveryCoordinator.SERVICE_PAIRING).also { listener ->
            runCatching {
                manager.discoverServices(AdbDiscoveryCoordinator.SERVICE_PAIRING, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { Log.w(TAG, "discover pairing failed: ${it.message}") }
        }
        connectListener = makeDiscoveryListener(AdbDiscoveryCoordinator.SERVICE_CONNECT).also { listener ->
            runCatching {
                manager.discoverServices(AdbDiscoveryCoordinator.SERVICE_CONNECT, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { Log.w(TAG, "discover connect failed: ${it.message}") }
        }
    }

    fun stop() {
        stopped = true
        val manager = nsd
        if (manager != null) {
            pairingListener?.let { runCatching { manager.stopServiceDiscovery(it) } }
            connectListener?.let { runCatching { manager.stopServiceDiscovery(it) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val callbacks = synchronized(lock) {
                    val copy = activeCallbacks.values.toList()
                    activeCallbacks.clear()
                    copy
                }
                for (cb in callbacks) {
                    runCatching {
                        manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                    }
                }
            }
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU) {
                val pendingResolves = synchronized(lock) {
                    val copy = activeTiramisuResolves.toList()
                    activeTiramisuResolves.clear()
                    copy
                }
                for (listener in pendingResolves) {
                    runCatching { manager.stopServiceResolution(listener) }
                }
            }
        }
        synchronized(lock) {
            legacyTimeout?.cancel(false)
            legacyTimeout = null
            resolveQueue.clear()
            tiramisuQueue.clear()
            resolvingLegacy = false
        }
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
        watchdog.shutdownNow()
        executor.shutdownNow()
    }

    private fun makeDiscoveryListener(serviceType: String): NsdManager.DiscoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
                Log.w(TAG, "start discovery failed ($type): $errorCode")
            }

            override fun onStopDiscoveryFailed(type: String, errorCode: Int) {
                Log.w(TAG, "stop discovery failed ($type): $errorCode")
            }

            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (stopped) return
                resolve(serviceType, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (stopped) return
                val name = serviceInfo.serviceName.orEmpty()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val cb = synchronized(lock) { activeCallbacks.remove("$serviceType:$name") }
                    if (cb != null && nsd != null) {
                        runCatching { nsd.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }
                    }
                }
                if (serviceType == AdbDiscoveryCoordinator.SERVICE_PAIRING) {
                    AdbDiscoveryCoordinator.onPairingServiceLost(name)
                } else {
                    AdbDiscoveryCoordinator.onConnectServiceLost(name)
                }
            }
        }

    private fun resolve(serviceType: String, serviceInfo: NsdServiceInfo) {
        val manager = nsd ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val key = "$serviceType:${serviceInfo.serviceName}"
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    synchronized(lock) { activeCallbacks.remove(key) }
                }

                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    if (stopped) return
                    handleResolved(serviceType, updated)
                }

                override fun onServiceLost() {
                    if (stopped) return
                    val name = serviceInfo.serviceName.orEmpty()
                    if (serviceType == AdbDiscoveryCoordinator.SERVICE_PAIRING) {
                        AdbDiscoveryCoordinator.onPairingServiceLost(name)
                    } else {
                        AdbDiscoveryCoordinator.onConnectServiceLost(name)
                    }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(lock) { activeCallbacks.remove(key) }
                }
            }
            val previous = synchronized(lock) { activeCallbacks.put(key, callback) }
            if (previous != null) {
                runCatching { manager.unregisterServiceInfoCallback(previous as NsdManager.ServiceInfoCallback) }
            }
            runCatching {
                manager.registerServiceInfoCallback(serviceInfo, executor, callback)
            }.onFailure {
                synchronized(lock) { activeCallbacks.remove(key) }
            }
            return
        }

        // Android 13 (API 33) enforces a low per-client concurrent resolve cap (FAILURE_MAX_LIMIT).
        // On busy office Wi-Fi with dozens of `_adb-tls-connect._tcp` broadcasts, unbounded parallel
        // resolves drop the local device's own connect port. Bound concurrency to 3 slots, prioritize
        // pairing services, and retry transient FAILURE_MAX_LIMIT / FAILURE_ALREADY_ACTIVE errors.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU) {
            synchronized(lock) {
                val entry = Triple(serviceType, serviceInfo, 0)
                if (serviceType == AdbDiscoveryCoordinator.SERVICE_PAIRING) {
                    tiramisuQueue.addFirst(entry)
                } else {
                    tiramisuQueue.addLast(entry)
                }
                drainTiramisuQueueLocked()
            }
            return
        }

        synchronized(lock) {
            // Prioritize local pairing service ahead of any connect services on busy LANs.
            if (serviceType == AdbDiscoveryCoordinator.SERVICE_PAIRING) {
                resolveQueue.addFirst(serviceType to serviceInfo)
            } else {
                resolveQueue.addLast(serviceType to serviceInfo)
            }
            if (!resolvingLegacy) {
                resolvingLegacy = true
                drainLegacyQueueLocked()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainTiramisuQueueLocked() {
        val manager = nsd ?: return
        if (stopped) return
        while (activeTiramisuResolves.size < MAX_TIRAMISU_CONCURRENT_RESOLVES && tiramisuQueue.isNotEmpty()) {
            val (serviceType, serviceInfo, attempt) = tiramisuQueue.removeFirst()
            val settled = AtomicBoolean(false)
            lateinit var listener: NsdManager.ResolveListener
            var timeoutTask: ScheduledFuture<*>? = null
            listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(failedInfo: NsdServiceInfo, errorCode: Int) {
                    if (settled.compareAndSet(false, true)) {
                        timeoutTask?.cancel(false)
                        synchronized(lock) {
                            activeTiramisuResolves.remove(listener)
                            drainTiramisuQueueLocked()
                        }
                        if (!stopped && attempt < MAX_TIRAMISU_RETRIES &&
                            (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE ||
                                errorCode == NsdManager.FAILURE_MAX_LIMIT)
                        ) {
                            runCatching {
                                watchdog.schedule({
                                    synchronized(lock) {
                                        if (!stopped) {
                                            tiramisuQueue.addLast(Triple(serviceType, serviceInfo, attempt + 1))
                                            drainTiramisuQueueLocked()
                                        }
                                    }
                                }, 250L * (attempt + 1), TimeUnit.MILLISECONDS)
                            }
                        }
                    }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    if (settled.compareAndSet(false, true)) {
                        timeoutTask?.cancel(false)
                        synchronized(lock) {
                            activeTiramisuResolves.remove(listener)
                            drainTiramisuQueueLocked()
                        }
                        if (!stopped) handleResolved(serviceType, resolved)
                    }
                }
            }
            activeTiramisuResolves.add(listener)
            timeoutTask = runCatching {
                watchdog.schedule({
                    if (settled.compareAndSet(false, true)) {
                        synchronized(lock) {
                            activeTiramisuResolves.remove(listener)
                            drainTiramisuQueueLocked()
                        }
                        runCatching { manager.stopServiceResolution(listener) }
                    }
                }, RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }.getOrNull()
            runCatching {
                manager.resolveService(serviceInfo, executor, listener)
            }.onFailure {
                if (settled.compareAndSet(false, true)) {
                    timeoutTask?.cancel(false)
                    activeTiramisuResolves.remove(listener)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyQueueLocked() {
        legacyTimeout?.cancel(false)
        legacyTimeout = null
        val manager = nsd
        if (stopped || manager == null || resolveQueue.isEmpty()) {
            resolvingLegacy = false
            return
        }
        val (serviceType, info) = resolveQueue.removeFirst()
        val settled = AtomicBoolean(false)
        legacyTimeout = runCatching {
            watchdog.schedule({
                if (settled.compareAndSet(false, true)) {
                    synchronized(lock) { drainLegacyQueueLocked() }
                }
            }, RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
        runCatching {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (settled.compareAndSet(false, true)) {
                        synchronized(lock) { drainLegacyQueueLocked() }
                    }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    if (settled.compareAndSet(false, true)) {
                        if (!stopped) handleResolved(serviceType, resolved)
                        synchronized(lock) { drainLegacyQueueLocked() }
                    }
                }
            })
        }.onFailure {
            if (settled.compareAndSet(false, true)) {
                drainLegacyQueueLocked()
            }
        }
    }

    private fun handleResolved(serviceType: String, info: NsdServiceInfo) {
        val port = info.port
        if (port !in 1..65535) return
        val localAddresses = LocalNetworkAddresses.currentLocalAddresses()
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses
        } else {
            @Suppress("DEPRECATION")
            listOfNotNull(info.host)
        }
        val preferredIpv4 = candidates
            .filterIsInstance<Inet4Address>()
            .map { LocalNetworkAddresses.normalizeHost(it.hostAddress) }
            .firstOrNull { LocalNetworkAddresses.isLocalDeviceHost(it, localAddresses) }
        val fallbackLocal = preferredIpv4 ?: candidates
            .map { LocalNetworkAddresses.normalizeHost(it.hostAddress) }
            .firstOrNull { LocalNetworkAddresses.isLocalDeviceHost(it, localAddresses) }
            ?: return
        val name = info.serviceName.orEmpty()
        Log.i(TAG, "local $serviceType discovered on $fallbackLocal:$port")
        if (serviceType == AdbDiscoveryCoordinator.SERVICE_PAIRING) {
            AdbDiscoveryCoordinator.onPairingServiceFound(name, fallbackLocal, port)
        } else {
            AdbDiscoveryCoordinator.onConnectServiceFound(name, fallbackLocal, port)
        }
    }

    companion object {
        private const val TAG = "PocketRunAdbMdns"
        private const val RESOLVE_TIMEOUT_MS = 2_500L
        private const val MAX_TIRAMISU_CONCURRENT_RESOLVES = 3
        private const val MAX_TIRAMISU_RETRIES = 3
    }
}
