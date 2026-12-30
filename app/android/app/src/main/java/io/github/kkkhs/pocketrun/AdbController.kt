package io.github.kkkhs.pocketrun

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.engine.control.AccessibilityBridge
import io.github.kkkhs.pocketrun.engine.control.AccessibilityControlBackend
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.engine.control.BaseDisplayControlPort
import io.github.kkkhs.pocketrun.engine.control.DeviceControlRouter
import io.github.kkkhs.pocketrun.engine.control.VirtualDisplayControlBackend
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPortRegistry
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbInvalidPairingCodeException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbPairingClient
import moe.shizuku.manager.adb.AdbTransport
import moe.shizuku.manager.adb.PreferenceAdbKeyStore

class AdbOperationException(val code: String, override val message: String) : Exception(message)

data class AdbStatusSnapshot(
    val connected: Boolean = false,
    val busy: Boolean = false,
    val port: Int = 0,
    val uid: Int = -1,
)

data class AdbDiscoveryUiSnapshot(
    val discovering: Boolean = false,
    val pairingServiceActive: Boolean = false,
    val pairingHost: String = "",
    val pairingPort: Int = 0,
    val connectHost: String = "",
    val connectPort: Int = 0,
    val pairingState: String = "",
    val pairingMessage: String = "",
    val notificationPermissionGranted: Boolean = true,
)

/**
 * Pure-Kotlin wireless ADB, NSD discovery, privileged UID 2000 backend and virtual display controller,
 * exposing direct coroutine and StateFlow access.
 */
class AdbController(
    private val context: Context,
    controlModeProvider: () -> AppControlMode = { AppControlMode.AUTO },
    showCursorProvider: () -> Boolean = { true },
) : Closeable {
    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "PocketRun-AdbWorker") }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "PocketRun-AdbTimer") }
    val backend = PrivilegedBackendController(context)
    internal val controlRouter: DeviceControlRouter = DeviceControlRouter.withModeProvider(
        virtualPort = BaseDisplayControlPort(
            backend = VirtualDisplayControlBackend(backend, context.packageName),
        ),
        accessibilityPort = BaseDisplayControlPort(
            backend = AccessibilityControlBackend(
                bridge = AccessibilityBridge.processBridge,
                showCursorProvider = showCursorProvider,
            ),
        ),
        modeProvider = controlModeProvider,
    )
    private val taskHostDisplayRegistration = TaskHostDisplayPortRegistry.install(controlRouter)

    private var active: Operation? = null
    private var backendBusy = false
    private var backendGeneration = 0L
    private var connection: AdbClient? = null
    private var connectionTransport: AdbTransport? = null
    private var connectionPort = 0
    private var connectionUid = -1
    private var disposed = false

    private val adbPrefs by lazy(LazyThreadSafetyMode.NONE) {
        context.getSharedPreferences("pocketrun_adb_identity", Context.MODE_PRIVATE)
    }
    private val key by lazy(LazyThreadSafetyMode.NONE) {
        AdbKey(PreferenceAdbKeyStore(adbPrefs), "pocketrun@android")
    }

    private val _status = MutableStateFlow(AdbStatusSnapshot())
    val status: StateFlow<AdbStatusSnapshot> = _status.asStateFlow()

    private val _display = MutableStateFlow(PrivilegedBackendController.DisplayInfo(false, -1))
    val display: StateFlow<PrivilegedBackendController.DisplayInfo> = _display.asStateFlow()

    private val _backendInfo = MutableStateFlow(backend.status())
    val backendInfo: StateFlow<PrivilegedBackendController.Info> = _backendInfo.asStateFlow()

    private enum class Kind(val needsConnection: Boolean) {
        Pair(false),
        Connect(false),
        Probe(true),
        StartBackend(true),
    }

    private class Operation(
        val kind: Kind,
        val port: Int,
        val preferredHost: String?,
        var transport: AdbTransport,
        var client: AdbClient? = null,
    ) {
        @Volatile var timedOut = false
    }

    fun startDiscovery() {
        if (Build.VERSION.SDK_INT < 30 || disposed) return
        runCatching { AdbDiscoveryCoordinator.startDiscovery(context, UI_DISCOVERY_OWNER) }
    }

    fun stopDiscovery() {
        runCatching { AdbDiscoveryCoordinator.stopDiscovery(UI_DISCOVERY_OWNER) }
    }

    fun getDiscoveryStatus(): AdbDiscoveryUiSnapshot {
        val snap = AdbDiscoveryCoordinator.snapshot()
        val effectiveConnectPort = if (snap.connectPort in 1..65535) {
            snap.connectPort
        } else {
            adbPrefs.getInt(KEY_LAST_CONNECT_PORT, 0)
        }
        return AdbDiscoveryUiSnapshot(
            discovering = snap.discovering,
            pairingServiceActive = snap.pairingServiceActive,
            pairingHost = snap.pairingHost,
            pairingPort = snap.pairingPort,
            connectHost = if (snap.connectPort in 1..65535) snap.connectHost else "",
            connectPort = effectiveConnectPort,
            pairingState = snap.pairingState,
            pairingMessage = snap.pairingMessage,
            notificationPermissionGranted = isNotificationPermissionGranted(),
        )
    }

    fun startPairingNotification(activity: Activity?): Boolean {
        if (Build.VERSION.SDK_INT < 30 || disposed) {
            throw AdbOperationException("E_ADB_UNAVAILABLE", "通知栏配对需要 Android 11 及以上。")
        }
        if (!isNotificationPermissionGranted()) {
            if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_POST_NOTIFICATIONS,
                )
            }
            return false
        }
        ContextCompat.startForegroundService(context, AdbPairingService.startIntent(context))
        return true
    }

    fun stopPairingNotification() {
        runCatching { context.stopService(AdbPairingService.stopIntent(context)) }
        AdbDiscoveryCoordinator.setPairingServiceActive(false)
    }

    suspend fun pair(port: Int, code: String) {
        val cleanCode = code.trim()
        if (!Regex("[0-9]{6}").matches(cleanCode)) {
            throw AdbOperationException("E_ADB_INPUT", "请输入系统显示的六位配对码。")
        }
        if (port !in 1..65535) {
            throw AdbOperationException("E_ADB_INPUT", "请输入 1～65535 的整数端口。")
        }
        begin(Kind.Pair, port, AdbDiscoveryCoordinator.discoveredHostForPort(port), cleanCode)
    }

    suspend fun pairAuto(code: String) {
        val cleanCode = code.trim()
        if (!Regex("[0-9]{6}").matches(cleanCode)) {
            throw AdbOperationException("E_ADB_INPUT", "请输入系统显示的六位配对码。")
        }
        val snap = AdbDiscoveryCoordinator.snapshot()
        if (snap.pairingPort !in 1..65535) {
            throw AdbOperationException(
                "E_ADB_NO_PAIRING_SERVICE",
                "未发现本机配对端口，请保持「使用配对码配对设备」弹窗打开或使用通知栏输入配对码。",
            )
        }
        begin(Kind.Pair, snap.pairingPort, snap.pairingHost.ifBlank { null }, cleanCode)
    }

    suspend fun connect(port: Int): Int {
        if (port !in 1..65535) {
            throw AdbOperationException("E_ADB_INPUT", "请输入 1～65535 的整数端口。")
        }
        return begin(Kind.Connect, port, AdbDiscoveryCoordinator.discoveredHostForPort(port), null) as Int
    }

    suspend fun connectAuto(): Int {
        val snap = AdbDiscoveryCoordinator.snapshot()
        if (snap.connectPort in 1..65535) {
            return begin(Kind.Connect, snap.connectPort, snap.connectHost.ifBlank { null }, null) as Int
        }
        val rememberedPort = adbPrefs.getInt(KEY_LAST_CONNECT_PORT, 0)
        if (rememberedPort in 1..65535) {
            return begin(Kind.Connect, rememberedPort, null, null) as Int
        }
        throw AdbOperationException(
            "E_ADB_NO_CONNECT_SERVICE",
            "尚未自动发现本机无线调试服务，请确认系统「无线调试」已开启并连接 Wi-Fi。",
        )
    }

    suspend fun startBackend(): PrivilegedBackendController.Info {
        val info = begin(Kind.StartBackend, 0, null, null) as PrivilegedBackendController.Info
        _backendInfo.value = info
        return info
    }

    suspend fun stopBackend() {
        runBackendAction {
            backend.stop()
            _backendInfo.value = backend.status()
            _display.value = PrivilegedBackendController.DisplayInfo(false, -1)
        }
    }

    suspend fun createDemoDisplay(): PrivilegedBackendController.DisplayInfo = runBackendAction {
        val info = backend.createDemoDisplay()
        _display.value = info
        _backendInfo.value = backend.status()
        info
    }

    suspend fun refreshDisplayStatus(): PrivilegedBackendController.DisplayInfo = runBackendAction {
        val info = runCatching { backend.displayStatus() }.getOrElse {
            PrivilegedBackendController.DisplayInfo(false, -1)
        }
        _display.value = info
        _backendInfo.value = backend.status()
        info
    }

    suspend fun releaseDisplay(): PrivilegedBackendController.DisplayInfo = runBackendAction {
        val info = backend.releaseDisplay()
        _display.value = info
        info
    }

    /**
     * Exits Android 12L+/OriginOS split-screen cleanly via our already-connected UID 2000 ADB shell
     * (exempt from Android 10+ BAL restrictions) by returning to HOME so StageCoordinator collapses,
     * then relaunching MainActivity with --windowingMode 1 (WINDOWING_MODE_FULLSCREEN).
     */
    suspend fun exitSplitScreenToFullscreen(): Boolean {
        val client = synchronized(lock) { connection } ?: return false
        val pkg = context.packageName
        val deferred = CompletableDeferred<Boolean>()
        worker.execute {
            val ok = runCatching {
                val cmd = "am start --display 0 -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; " +
                    "sleep 0.35; " +
                    "am start --display 0 --windowingMode 1 -f 0x10200000 -n $pkg/.MainActivity >/dev/null 2>&1"
                shellOutput(client, cmd)
                true
            }.getOrDefault(false)
            deferred.complete(ok)
        }
        return deferred.await()
    }

    suspend fun captureLiveFrame(expectedDisplayId: Int): PrivilegedBackendController.LiveFrame {
        val epoch = backend.queryGeneration()
        return runBackendAction(bounded = true) {
            backend.captureLiveBitmap(expectedDisplayId, epoch)
        }
    }

    suspend fun injectAppTap(expectedDisplayId: Int, x: Int, y: Int): Boolean {
        val epoch = backend.queryGeneration()
        return runBackendAction(bounded = true) {
            backend.injectAppTap(expectedDisplayId, x.coerceIn(0, 719), y.coerceIn(0, 1279), epoch)
        }
    }

    suspend fun injectAppSwipe(
        expectedDisplayId: Int,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): Boolean {
        val epoch = backend.queryGeneration()
        return runBackendAction(bounded = true) {
            backend.injectAppSwipe(
                expectedDisplayId,
                x1.coerceIn(0, 719),
                y1.coerceIn(0, 1279),
                x2.coerceIn(0, 719),
                y2.coerceIn(0, 1279),
                durationMs.coerceIn(100, 1500),
                epoch,
            )
        }
    }

    suspend fun injectAppText(expectedDisplayId: Int, text: String): Boolean {
        if (!DisplayInputPolicy.acceptsAppText(text)) {
            throw AdbOperationException("E_ADB_INPUT", "输入内容不能为空或超过 256 字符。")
        }
        val epoch = backend.queryGeneration()
        return runBackendAction(bounded = true) {
            backend.injectAppText(expectedDisplayId, text, epoch)
        }
    }

    suspend fun injectAppKey(expectedDisplayId: Int, key: String): Boolean {
        val keyCode = DisplayInputPolicy.ALLOWED_KEYS[key.trim().uppercase()]
            ?: throw AdbOperationException("E_ADB_INPUT", "不支持的按键：$key")
        val epoch = backend.queryGeneration()
        return runBackendAction(bounded = true) {
            backend.injectAppKey(expectedDisplayId, keyCode, epoch)
        }
    }

    fun getBackendStatus(): PrivilegedBackendController.Info = backend.status().also { _backendInfo.value = it }

    fun getStatusSnapshot(): AdbStatusSnapshot = synchronized(lock) {
        AdbStatusSnapshot(
            connected = connection != null,
            busy = active != null || backendBusy,
            port = connectionPort,
            uid = connectionUid,
        )
    }

    fun disconnect() {
        synchronized(lock) {
            if (disposed) return
            backend.cancelStart()
            active?.transport?.cancel()
            connection?.close()
            clearConnectionLocked()
            publishStatusLocked()
        }
    }

    private suspend fun begin(kind: Kind, port: Int, preferredHost: String?, code: String?): Any? {
        val deferred = CompletableDeferred<Any?>()
        synchronized(lock) {
            if (Build.VERSION.SDK_INT < 30 || disposed) {
                deferred.completeExceptionally(
                    AdbOperationException("E_ADB_UNAVAILABLE", "无线配对需要 Android 11 及以上，并且模块仍可用。"),
                )
                return@synchronized
            }
            if (active != null || backendBusy) {
                deferred.completeExceptionally(
                    AdbOperationException("E_ADB_BUSY", "已有操作进行中，请先取消或等待。"),
                )
                return@synchronized
            }
            if (kind.needsConnection != (connection != null)) {
                deferred.completeExceptionally(
                    AdbOperationException(
                        "E_ADB_STATE",
                        if (kind.needsConnection) "请先连接 ADB。" else "请先断开当前 ADB 连接。",
                    ),
                )
                return@synchronized
            }
            val operation = Operation(
                kind = kind,
                port = if (kind.needsConnection) connectionPort else port,
                preferredHost = if (kind.needsConnection) null else preferredHost,
                transport = if (kind.needsConnection) checkNotNull(connectionTransport) else AdbTransport(),
                client = if (kind.needsConnection) connection else null,
            )
            active = operation
            publishStatusLocked()
            val deadline = timer.schedule({
                synchronized(lock) {
                    if (active === operation) {
                        operation.timedOut = true
                        operation.transport.cancel()
                        if (operation.kind == Kind.StartBackend) backend.cancelStart()
                    }
                }
            }, 15, TimeUnit.SECONDS)
            worker.execute { runOperation(operation, code, deferred, deadline) }
        }
        return deferred.await()
    }

    private fun runOperation(
        operation: Operation,
        code: String?,
        deferred: CompletableDeferred<Any?>,
        deadline: java.util.concurrent.ScheduledFuture<*>,
    ) {
        var result: Any? = null
        var failure: Exception? = null
        try {
            operation.transport.beginDeadline()
            when (operation.kind) {
                Kind.Pair -> {
                    pairOnLocalHosts(operation, checkNotNull(code))
                    AdbDiscoveryCoordinator.updatePairingResult("paired", "配对成功，可以一键连接虚拟屏。")
                }
                Kind.Connect, Kind.Probe -> {
                    val client = connectedClient(operation)
                    result = probeUid(client)
                }
                Kind.StartBackend -> {
                    val client = checkNotNull(operation.client)
                    result = backend.start { command -> shellOutput(client, command) }
                }
            }
            operation.transport.checkActive()
        } catch (error: Exception) {
            failure = error
        } finally {
            deadline.cancel(false)
            if (failure != null && operation.kind == Kind.StartBackend) {
                backend.cancelStart()
                runCatching { backend.stop() }
            }
            synchronized(lock) {
                if (disposed || operation.transport.cancelled) {
                    failure = IllegalStateException("操作已取消。")
                }
                if (failure == null && operation.kind != Kind.Pair) {
                    connection = operation.client
                    connectionTransport = operation.transport
                    connectionPort = operation.port
                    if (operation.kind == Kind.Connect) {
                        adbPrefs.edit().putInt(KEY_LAST_CONNECT_PORT, operation.port).apply()
                    }
                    if (operation.kind != Kind.StartBackend) connectionUid = result as Int
                } else {
                    if (failure != null && operation.kind == Kind.Connect &&
                        adbPrefs.getInt(KEY_LAST_CONNECT_PORT, 0) == operation.port
                    ) {
                        adbPrefs.edit().remove(KEY_LAST_CONNECT_PORT).apply()
                    }
                    operation.client?.close()
                    operation.transport.close()
                    if (operation.kind.needsConnection) clearConnectionLocked()
                }
                if (active === operation) active = null
                publishStatusLocked()
            }
        }
        val error = failure
        if (error == null) {
            deferred.complete(result)
        } else {
            val errCode = when {
                operation.timedOut -> "E_ADB_TIMEOUT"
                operation.transport.cancelled -> "E_ADB_CANCELLED"
                error is AdbInvalidPairingCodeException -> "E_ADB_PAIRING"
                else -> "E_ADB_OPERATION"
            }
            val errMsg = when {
                operation.timedOut -> "操作超时，连接已关闭。"
                operation.transport.cancelled -> "操作已取消，连接已关闭。"
                error is AdbInvalidPairingCodeException -> "配对失败，请检查配对码和配对端口。"
                else -> error.message ?: "ADB 操作失败，请检查无线调试和端口。"
            }
            deferred.completeExceptionally(AdbOperationException(errCode, errMsg))
        }
    }

    private suspend fun <T> runBackendAction(bounded: Boolean = false, action: () -> T): T {
        val deferred = CompletableDeferred<T>()
        synchronized(lock) {
            if (disposed) {
                deferred.completeExceptionally(AdbOperationException("E_ADB_UNAVAILABLE", "模块已关闭。"))
                return@synchronized
            }
            if (active != null || backendBusy) {
                deferred.completeExceptionally(AdbOperationException("E_ADB_BUSY", "已有操作进行中，请先取消或等待。"))
                return@synchronized
            }
            backendBusy = true
            publishStatusLocked()
            val request = ++backendGeneration
            var settled = false
            val deadline = if (bounded) timer.schedule({
                synchronized(lock) {
                    if (!settled && !disposed && backendGeneration == request) {
                        settled = true
                        backendGeneration++
                        backend.invalidateQueries()
                        deferred.completeExceptionally(
                            AdbOperationException("E_BACKEND_TIMEOUT", "虚拟屏操作超时，请稍后重试。"),
                        )
                    }
                }
            }, 4, TimeUnit.SECONDS) else null
            worker.execute {
                var result: T? = null
                var failure: Exception? = null
                try {
                    result = action()
                    if (bounded && !backend.status().running) error("shell 后端已经退出。")
                } catch (error: Exception) {
                    failure = error
                } finally {
                    deadline?.cancel(false)
                    synchronized(lock) {
                        backendBusy = false
                        publishStatusLocked()
                        if (!settled) {
                            settled = true
                            if (disposed || backendGeneration != request) {
                                deferred.completeExceptionally(AdbOperationException("E_BACKEND_CANCELLED", "后端操作已失效。"))
                            } else if (failure == null) {
                                @Suppress("UNCHECKED_CAST")
                                deferred.complete(result as T)
                            } else {
                                deferred.completeExceptionally(
                                    AdbOperationException("E_BACKEND_OPERATION", failure?.message ?: "shell 后端操作失败。"),
                                )
                            }
                        }
                    }
                }
            }
        }
        return deferred.await()
    }

    private fun pairOnLocalHosts(operation: Operation, code: String) {
        val candidates = LocalNetworkAddresses.preferredCandidateHosts(operation.preferredHost)
        var lastError: Exception? = null
        for ((index, host) in candidates.withIndex()) {
            if (index > 0) {
                synchronized(lock) {
                    if (disposed || operation.timedOut || operation.transport.cancelled) {
                        throw IllegalStateException("操作已取消。")
                    }
                    operation.transport.close()
                    operation.transport = AdbTransport()
                }
                operation.transport.beginDeadline()
            }
            try {
                AdbPairingClient(host, operation.port, code, key, operation.transport).use {
                    if (!it.start()) throw AdbInvalidPairingCodeException()
                }
                return
            } catch (invalid: AdbInvalidPairingCodeException) {
                throw invalid
            } catch (io: IOException) {
                lastError = io
            }
        }
        throw lastError ?: IOException("无法连接本机无线调试配对端口。")
    }

    private fun connectedClient(operation: Operation): AdbClient {
        operation.client?.let { return it }
        val candidates = LocalNetworkAddresses.preferredCandidateHosts(operation.preferredHost)
        var lastError: Exception? = null
        for ((index, host) in candidates.withIndex()) {
            if (index > 0) {
                synchronized(lock) {
                    if (disposed || operation.timedOut || operation.transport.cancelled) {
                        throw IllegalStateException("操作已取消。")
                    }
                    operation.client?.close()
                    operation.client = null
                    operation.transport.close()
                    operation.transport = AdbTransport()
                }
                operation.transport.beginDeadline()
            }
            val candidate = AdbClient(host, operation.port, key, operation.transport)
            try {
                operation.client = candidate
                candidate.connect(requireTls = true)
                return candidate
            } catch (io: IOException) {
                candidate.close()
                operation.client = null
                lastError = io
            }
        }
        throw lastError ?: IOException("无法连接本机无线调试端口。")
    }

    private fun isNotificationPermissionGranted(): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }

    private fun probeUid(client: AdbClient): Int {
        val output = ByteArrayOutputStream()
        client.shellCommand("id -u") { chunk ->
            require(output.size() + chunk.size <= 1024) { "连接验证输出过大。" }
            output.write(chunk)
        }
        val uid = output.toString("UTF-8").trim().toIntOrNull()
        require(uid != null && uid >= 0) { "连接端未返回有效 UID。" }
        return uid
    }

    private fun shellOutput(client: AdbClient, command: String): String {
        val output = ByteArrayOutputStream()
        client.shellCommand(command) { chunk ->
            require(output.size() + chunk.size <= 1024) { "后端启动输出过大。" }
            output.write(chunk)
        }
        return output.toString("UTF-8")
    }

    private fun clearConnectionLocked() {
        connection = null
        connectionTransport = null
        connectionPort = 0
        connectionUid = -1
    }

    private fun publishStatusLocked() {
        _status.value = AdbStatusSnapshot(
            connected = connection != null,
            busy = active != null || backendBusy,
            port = connectionPort,
            uid = connectionUid,
        )
    }

    override fun close() {
        runCatching { AdbDiscoveryCoordinator.stopDiscovery(UI_DISCOVERY_OWNER) }
        taskHostDisplayRegistration.close()
        synchronized(lock) {
            disposed = true
            backendGeneration++
            backend.invalidateQueries()
            backend.cancelStart()
            active?.transport?.cancel()
            connection?.close()
            clearConnectionLocked()
            timer.shutdownNow()
            worker.shutdown()
        }
        backend.close()
    }

    companion object {
        private const val UI_DISCOVERY_OWNER = "adb_controller_ui"
        private const val REQ_POST_NOTIFICATIONS = 10042
        private const val KEY_LAST_CONNECT_PORT = "last_connect_port"
    }
}
