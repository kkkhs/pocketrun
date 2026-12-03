package io.github.kkkhs.pocketrun

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.WritableMap
import com.facebook.react.module.annotations.ReactModule
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbInvalidPairingCodeException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbPairingClient
import moe.shizuku.manager.adb.AdbTransport
import moe.shizuku.manager.adb.PreferenceAdbKeyStore

@ReactModule(name = AdbModule.NAME)
class AdbModule(private val context: ReactApplicationContext) : NativePocketRunAdbSpec(context) {
    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor()
    private val timer = Executors.newSingleThreadScheduledExecutor()
    private val backend = PrivilegedBackendController(context)
    private val taskHostDisplayRegistration = io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPortRegistry.install(
        BinderTaskHostDisplayPort(backend, context.packageName),
    )
    private var active: Operation? = null
    private var backendBusy = false
    private var backendGeneration = 0L
    private var connection: AdbClient? = null
    private var connectionTransport: AdbTransport? = null
    private var connectionPort = 0
    private var connectionUid = -1
    private var disposed = false
    private val adbPrefs by lazy(LazyThreadSafetyMode.NONE) {
        context.getSharedPreferences("pocketrun_adb_identity", 0)
    }
    private val key by lazy(LazyThreadSafetyMode.NONE) {
        AdbKey(PreferenceAdbKeyStore(adbPrefs), "pocketrun@android")
    }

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

    override fun getName() = NAME

    override fun pair(port: Double, code: String, promise: Promise) {
        try {
            require(Regex("[0-9]{6}").matches(code)) { "请输入系统显示的六位配对码。" }
            val checked = checkedPort(port)
            begin(Kind.Pair, checked, AdbDiscoveryCoordinator.discoveredHostForPort(checked), code, promise)
        } catch (error: Exception) {
            promise.reject("E_ADB_INPUT", error.message)
        }
    }

    override fun connect(port: Double, promise: Promise) {
        try {
            val checked = checkedPort(port)
            begin(Kind.Connect, checked, AdbDiscoveryCoordinator.discoveredHostForPort(checked), null, promise)
        } catch (error: Exception) {
            promise.reject("E_ADB_INPUT", error.message)
        }
    }

    override fun pairAuto(code: String, promise: Promise) {
        try {
            val cleanCode = code.trim()
            require(Regex("[0-9]{6}").matches(cleanCode)) { "请输入系统显示的六位配对码。" }
            val snap = AdbDiscoveryCoordinator.snapshot()
            if (snap.pairingPort !in 1..65535) {
                promise.reject(
                    "E_ADB_NO_PAIRING_SERVICE",
                    "未发现本机配对端口，请保持「使用配对码配对设备」弹窗打开或使用通知栏输入配对码。",
                )
                return
            }
            begin(Kind.Pair, snap.pairingPort, snap.pairingHost.ifBlank { null }, cleanCode, promise)
        } catch (error: Exception) {
            promise.reject("E_ADB_INPUT", error.message)
        }
    }

    override fun connectAuto(promise: Promise) {
        try {
            val snap = AdbDiscoveryCoordinator.snapshot()
            if (snap.connectPort in 1..65535) {
                begin(Kind.Connect, snap.connectPort, snap.connectHost.ifBlank { null }, null, promise)
                return
            }
            val rememberedPort = adbPrefs.getInt(KEY_LAST_CONNECT_PORT, 0)
            if (rememberedPort in 1..65535) {
                begin(Kind.Connect, rememberedPort, null, null, promise)
                return
            }
            promise.reject(
                "E_ADB_NO_CONNECT_SERVICE",
                "尚未自动发现本机无线调试服务，请确认系统「无线调试」已开启并连接 Wi-Fi。",
            )
        } catch (error: Exception) {
            promise.reject("E_ADB_INPUT", error.message)
        }
    }

    override fun startDiscovery(promise: Promise) {
        try {
            if (Build.VERSION.SDK_INT < 30 || disposed) {
                promise.reject("E_ADB_UNAVAILABLE", "自动发现需要 Android 11 及以上。")
                return
            }
            AdbDiscoveryCoordinator.startDiscovery(context, UI_DISCOVERY_OWNER)
            promise.resolve(null)
        } catch (error: Exception) {
            promise.reject("E_ADB_DISCOVERY", error.message ?: "启动无线调试发现失败。")
        }
    }

    override fun stopDiscovery(promise: Promise) {
        runCatching { AdbDiscoveryCoordinator.stopDiscovery(UI_DISCOVERY_OWNER) }
        promise.resolve(null)
    }

    override fun getDiscoveryStatus(promise: Promise) {
        val snap = AdbDiscoveryCoordinator.snapshot()
        val effectiveConnectPort = if (snap.connectPort in 1..65535) {
            snap.connectPort
        } else {
            adbPrefs.getInt(KEY_LAST_CONNECT_PORT, 0)
        }
        val granted = isNotificationPermissionGranted()
        promise.resolve(
            Arguments.createMap().apply {
                putBoolean("discovering", snap.discovering)
                putBoolean("pairingServiceActive", snap.pairingServiceActive)
                putString("pairingHost", snap.pairingHost)
                putInt("pairingPort", snap.pairingPort)
                putString("connectHost", if (snap.connectPort in 1..65535) snap.connectHost else "")
                putInt("connectPort", effectiveConnectPort)
                putString("pairingState", snap.pairingState)
                putString("pairingMessage", snap.pairingMessage)
                putBoolean("notificationPermissionGranted", granted)
            },
        )
    }

    override fun startPairingNotification(promise: Promise) {
        try {
            if (Build.VERSION.SDK_INT < 30 || disposed) {
                promise.reject("E_ADB_UNAVAILABLE", "通知栏配对需要 Android 11 及以上。")
                return
            }
            if (!isNotificationPermissionGranted()) {
                val activity = context.currentActivity
                if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ActivityCompat.requestPermissions(
                        activity,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        REQ_POST_NOTIFICATIONS,
                    )
                }
                promise.resolve(false)
                return
            }
            ContextCompat.startForegroundService(context, AdbPairingService.startIntent(context))
            promise.resolve(true)
        } catch (error: Exception) {
            promise.reject("E_ADB_PAIRING_SVC", error.message ?: "无法启动配对通知服务。")
        }
    }

    override fun stopPairingNotification(promise: Promise) {
        runCatching { context.stopService(AdbPairingService.stopIntent(context)) }
        AdbDiscoveryCoordinator.setPairingServiceActive(false)
        promise.resolve(null)
    }

    override fun probe(promise: Promise) {
        begin(Kind.Probe, 0, null, null, promise)
    }

    override fun startBackend(promise: Promise) {
        begin(Kind.StartBackend, 0, null, null, promise)
    }

    override fun pingBackend(promise: Promise) {
        runBackendAction(promise) { backendMap(backend.ping()) }
    }

    override fun stopBackend(promise: Promise) {
        runBackendAction(promise) {
            backend.stop()
            null
        }
    }

    override fun getBackendStatus(promise: Promise) {
        promise.resolve(backendMap(backend.status()))
    }

    override fun createDemoDisplay(promise: Promise) {
        runBackendAction(promise) { displayMap(backend.createDemoDisplay()) }
    }

    override fun getDisplayStatus(promise: Promise) {
        runBackendAction(promise) { displayMap(backend.displayStatus()) }
    }

    override fun releaseDisplay(promise: Promise) {
        runBackendAction(promise) { displayMap(backend.releaseDisplay()) }
    }

    override fun captureScreenshot(expectedDisplayId: Double, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch -> screenshotMap(backend.captureScreenshot(id, epoch)) }
    }

    override fun dumpUiTree(expectedDisplayId: Double, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch -> uiTreeMap(backend.dumpUiTree(id, epoch)) }
    }

    override fun injectTap(expectedDisplayId: Double, x: Double, y: Double, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            backend.injectTap(id, checkedInteger(x, 0, 719, "x"), checkedInteger(y, 0, 1279, "y"), epoch)
        }
    }

    override fun injectText(expectedDisplayId: Double, text: String, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            require(text.length in 1..64 && text.all { it in ' '..'~' }) { "仅允许最多 64 个可打印 ASCII 字符。" }
            backend.injectText(id, text, epoch)
        }
    }

    override fun injectAppTap(expectedDisplayId: Double, x: Double, y: Double, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            backend.injectAppTap(id, checkedInteger(x, 0, 719, "x"), checkedInteger(y, 0, 1279, "y"), epoch)
        }
    }

    override fun injectAppSwipe(
        expectedDisplayId: Double,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        durationMs: Double,
        promise: Promise,
    ) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            backend.injectAppSwipe(
                id,
                checkedInteger(x1, 0, 719, "x1"),
                checkedInteger(y1, 0, 1279, "y1"),
                checkedInteger(x2, 0, 719, "x2"),
                checkedInteger(y2, 0, 1279, "y2"),
                checkedInteger(durationMs, 100, 1500, "durationMs"),
                epoch,
            )
        }
    }

    override fun injectAppText(expectedDisplayId: Double, text: String, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            require(DisplayInputPolicy.acceptsAppText(text)) { "输入内容不能为空或超过 256 字符。" }
            backend.injectAppText(id, text, epoch)
        }
    }

    override fun injectAppKey(expectedDisplayId: Double, key: String, promise: Promise) {
        runDisplayAction(expectedDisplayId, promise) { id, epoch ->
            val keyCode = DisplayInputPolicy.ALLOWED_KEYS[key.trim().uppercase()]
                ?: throw IllegalArgumentException("不支持的按键：$key")
            backend.injectAppKey(id, keyCode, epoch)
        }
    }

    private fun runDisplayAction(expectedDisplayId: Double, promise: Promise, action: (Int, Long) -> Any?) {
        try {
            val id = checkedInteger(expectedDisplayId, 1, Int.MAX_VALUE, "expectedDisplayId")
            val epoch = backend.queryGeneration()
            runBackendAction(promise, bounded = true) { action(id, epoch) }
        } catch (error: Exception) {
            promise.reject("E_ADB_INPUT", error.message)
        }
    }

    private fun checkedInteger(value: Double, minimum: Int, maximum: Int, name: String): Int {
        require(value.isFinite() && value >= minimum.toDouble() && value <= maximum.toDouble() && value % 1.0 == 0.0) {
            "$name 必须是 $minimum～$maximum 的有限整数。"
        }
        return value.toInt()
    }

    private fun checkedPort(port: Double): Int {
        require(port.isFinite() && port in 1.0..65535.0 && port % 1.0 == 0.0) {
            "请输入 1～65535 的整数端口。"
        }
        return port.toInt()
    }

    private fun begin(kind: Kind, port: Int, preferredHost: String?, code: String?, promise: Promise) {
        synchronized(lock) {
            if (Build.VERSION.SDK_INT < 30 || disposed) {
                promise.reject("E_ADB_UNAVAILABLE", "无线配对需要 Android 11 及以上，并且模块仍可用。")
                return
            }
            if (active != null || backendBusy) {
                promise.reject("E_ADB_BUSY", "已有操作进行中，请先取消或等待。")
                return
            }
            if (kind.needsConnection != (connection != null)) {
                promise.reject(
                    "E_ADB_STATE",
                    if (kind.needsConnection) "请先连接 ADB。" else "请先断开当前 ADB 连接。",
                )
                return
            }
            val operation = Operation(
                kind,
                if (kind.needsConnection) connectionPort else port,
                if (kind.needsConnection) null else preferredHost,
                if (kind.needsConnection) checkNotNull(connectionTransport) else AdbTransport(),
                if (kind.needsConnection) connection else null,
            )
            active = operation
            val deadline = timer.schedule({
                synchronized(lock) {
                    if (active === operation) {
                        operation.timedOut = true
                        operation.transport.cancel()
                        if (operation.kind == Kind.StartBackend) backend.cancelStart()
                    }
                }
            }, 15, TimeUnit.SECONDS)
            worker.execute { runOperation(operation, code, promise, deadline) }
        }
    }

    private fun runOperation(
        operation: Operation,
        code: String?,
        promise: Promise,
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
                    result = backendMap(backend.start { command -> shellOutput(client, command) })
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
            }
        }
        val error = failure
        if (error == null) promise.resolve(result)
        else promise.reject(
            when {
                operation.timedOut -> "E_ADB_TIMEOUT"
                operation.transport.cancelled -> "E_ADB_CANCELLED"
                error is AdbInvalidPairingCodeException -> "E_ADB_PAIRING"
                else -> "E_ADB_OPERATION"
            },
            when {
                operation.timedOut -> "操作超时，连接已关闭。"
                operation.transport.cancelled -> "操作已取消，连接已关闭。"
                error is AdbInvalidPairingCodeException -> "配对失败，请检查配对码和配对端口。"
                else -> error.message ?: "ADB 操作失败，请检查无线调试和端口。"
            },
        )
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

    private fun runBackendAction(promise: Promise, bounded: Boolean = false, action: () -> Any?) {
        synchronized(lock) {
            if (disposed) {
                promise.reject("E_ADB_UNAVAILABLE", "模块已关闭。")
                return
            }
            if (active != null || backendBusy) {
                promise.reject("E_ADB_BUSY", "已有操作进行中，请先取消或等待。")
                return
            }
            backendBusy = true
            val request = ++backendGeneration
            var settled = false
            val deadline = if (bounded) timer.schedule({
                synchronized(lock) {
                    if (!settled && !disposed && backendGeneration == request) {
                        settled = true
                        backendGeneration++
                        backend.invalidateQueries()
                        promise.reject("E_BACKEND_TIMEOUT", "虚拟屏操作超时；旧结果已丢弃，请等待后端结束当前操作。")
                    }
                }
            }, 4, TimeUnit.SECONDS) else null
            worker.execute {
                var result: Any? = null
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
                        if (!settled) {
                            settled = true
                            if (disposed || backendGeneration != request) {
                                promise.reject("E_BACKEND_CANCELLED", "后端操作已失效，结果已丢弃。")
                            } else if (failure == null) {
                                promise.resolve(result)
                            } else {
                                promise.reject("E_BACKEND_OPERATION", failure?.message ?: "shell 后端操作失败。")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun disconnect(promise: Promise) {
        synchronized(lock) {
            if (disposed) {
                promise.reject("E_ADB_UNAVAILABLE", "模块已关闭。")
                return
            }
            backend.cancelStart()
            active?.transport?.cancel()
            connection?.close()
            clearConnectionLocked()
            worker.execute { promise.resolve(null) }
        }
    }

    override fun getStatus(promise: Promise) {
        val snapshot = synchronized(lock) {
            Arguments.createMap().apply {
                putBoolean("connected", connection != null)
                putBoolean("busy", active != null || backendBusy)
                putInt("port", connectionPort)
                putInt("uid", connectionUid)
            }
        }
        promise.resolve(snapshot)
    }

    private fun clearConnectionLocked() {
        connection = null
        connectionTransport = null
        connectionPort = 0
        connectionUid = -1
    }

    override fun invalidate() {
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
        super.invalidate()
    }

    private fun backendMap(info: PrivilegedBackendController.Info): WritableMap =
        Arguments.createMap().apply {
            putBoolean("running", info.running)
            putInt("uid", info.uid)
            putInt("pid", info.pid)
            putString("reply", info.reply)
        }

    private fun displayMap(info: PrivilegedBackendController.DisplayInfo): WritableMap =
        Arguments.createMap().apply {
            putBoolean("active", info.active)
            putInt("displayId", info.displayId)
        }

    private fun screenshotMap(info: PrivilegedBackendController.ScreenshotInfo): WritableMap =
        Arguments.createMap().apply {
            putInt("displayId", info.displayId)
            putInt("width", info.width)
            putInt("height", info.height)
            putString("frameTimestampNanos", info.frameTimestampNanos)
            putString("uri", info.uri)
        }

    private fun uiTreeMap(info: PrivilegedBackendController.UiTreeInfo): WritableMap =
        Arguments.createMap().apply {
            putInt("displayId", info.displayId)
            putString("status", info.status)
            putBoolean("truncated", info.truncated)
            putInt("nodeCount", info.nodeCount)
            putString("json", info.json)
        }

    companion object {
        const val NAME = "PocketRunAdb"
        private const val UI_DISCOVERY_OWNER = "adb_module_ui"
        private const val REQ_POST_NOTIFICATIONS = 10042
        private const val KEY_LAST_CONNECT_PORT = "last_connect_port"
    }
}
