package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.AdbController
import io.github.kkkhs.pocketrun.AdbDiscoveryUiSnapshot
import io.github.kkkhs.pocketrun.AdbOperationException
import io.github.kkkhs.pocketrun.AdbStatusSnapshot
import io.github.kkkhs.pocketrun.PrivilegedBackendController
import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow ADB wireless discovery/pairing/connect contract for pure-JVM testing of [WirelessSetupViewModel]. */
internal interface WirelessAdbGateway {
    fun startDiscovery()
    fun stopDiscovery()
    fun getDiscoveryStatus(): AdbDiscoveryUiSnapshot
    fun getBackendStatus(): PrivilegedBackendController.Info
    fun getStatusSnapshot(): AdbStatusSnapshot
    fun startPairingNotification(activity: Activity?): Boolean
    suspend fun pair(port: Int, code: String)
    suspend fun pairAuto(code: String)
    suspend fun connect(port: Int): Int
    suspend fun connectAuto(): Int
    suspend fun startBackend(): PrivilegedBackendController.Info
    suspend fun createDemoDisplay(): PrivilegedBackendController.DisplayInfo
    suspend fun exitSplitScreenToFullscreen(): Boolean
}

internal class AdbWirelessGateway(
    private val adb: AdbController,
) : WirelessAdbGateway {
    override fun startDiscovery() = adb.startDiscovery()
    override fun stopDiscovery() = adb.stopDiscovery()
    override fun getDiscoveryStatus(): AdbDiscoveryUiSnapshot = adb.getDiscoveryStatus()
    override fun getBackendStatus(): PrivilegedBackendController.Info = adb.getBackendStatus()
    override fun getStatusSnapshot(): AdbStatusSnapshot = adb.getStatusSnapshot()
    override fun startPairingNotification(activity: Activity?): Boolean = adb.startPairingNotification(activity)
    override suspend fun pair(port: Int, code: String) = adb.pair(port, code)
    override suspend fun pairAuto(code: String) = adb.pairAuto(code)
    override suspend fun connect(port: Int): Int = adb.connect(port)
    override suspend fun connectAuto(): Int = adb.connectAuto()
    override suspend fun startBackend(): PrivilegedBackendController.Info = adb.startBackend()
    override suspend fun createDemoDisplay(): PrivilegedBackendController.DisplayInfo = adb.createDemoDisplay()
    override suspend fun exitSplitScreenToFullscreen(): Boolean = adb.exitSplitScreenToFullscreen()
}

@Immutable
internal data class WirelessSetupUiState(
    val discovery: AdbDiscoveryUiSnapshot = AdbDiscoveryUiSnapshot(),
    val autoPairCode: String = "",
    val showAdvanced: Boolean = false,
    val connectPort: String = "",
    val pairPort: String = "",
    val pairCode: String = "",
    val busy: Boolean = false,
    val awaitingConnectPort: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
) {
    val hasConnect: Boolean get() = discovery.connectPort > 0
    val hasPairing: Boolean get() = discovery.pairingPort > 0
    val wirelessDetected: Boolean get() = hasConnect || hasPairing
    val pairedNotice: String?
        get() = discovery.pairingMessage.takeIf { discovery.pairingState == "paired" && progress == null }
    val displayError: String?
        get() = error ?: discovery.pairingMessage.takeIf { discovery.pairingState == "error" }
}

internal sealed interface WirelessSetupEffect {
    data class Ready(val displayId: Int) : WirelessSetupEffect
}

/**
 * ViewModel owning wireless ADB NSD discovery polling, 6-digit auto-pairing,
 * Android 13 post-pair mdnsd recovery, and virtual-display startup retries.
 */
internal class WirelessSetupViewModel(
    private val adbGateway: WirelessAdbGateway,
    private val readinessRefresher: suspend () -> Unit,
    private val openWirelessSettings: () -> Boolean,
    private val exitSplitScreenFallback: (Activity?) -> Boolean,
    private val isInMultiWindow: (Activity?) -> Boolean = { activity ->
        activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInMultiWindowMode
    },
    private val pollIntervalMs: Long = 1_000L,
    private val discoveryRetryDelayMs: Long = 400L,
    private val reconnectBaseDelayMs: Long = 650L,
    private val reconnectStepDelayMs: Long = 300L,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        WirelessSetupUiState(discovery = runCatching { adbGateway.getDiscoveryStatus() }.getOrDefault(AdbDiscoveryUiSnapshot())),
    )
    val uiState: StateFlow<WirelessSetupUiState> = _uiState.asStateFlow()

    private val _effects = Channel<WirelessSetupEffect>(Channel.BUFFERED)
    val effects: Flow<WirelessSetupEffect> = _effects.receiveAsFlow()

    private var pollingJob: Job? = null
    private var operationJob: Job? = null
    private var activityRef: WeakReference<Activity>? = null

    fun attachActivity(activity: Activity?) {
        activityRef = activity?.let(::WeakReference)
    }

    fun startDiscoveryObserving() {
        adbGateway.startDiscovery()
        refreshDiscoverySnapshot()
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            while (true) {
                refreshDiscoverySnapshot()
                delay(pollIntervalMs)
            }
        }
    }

    fun stopDiscoveryObserving() {
        pollingJob?.cancel()
        pollingJob = null
        adbGateway.stopDiscovery()
        activityRef = null
    }

    fun resetSession() {
        operationJob?.cancel()
        operationJob = null
        _uiState.value = WirelessSetupUiState(
            discovery = runCatching { adbGateway.getDiscoveryStatus() }.getOrDefault(AdbDiscoveryUiSnapshot()),
        )
    }

    fun onAutoPairCodeChanged(raw: String, activity: Activity? = activityRef?.get()) {
        val digits = raw.filter(Char::isDigit).take(6)
        _uiState.update { it.copy(autoPairCode = digits) }
        val state = _uiState.value
        if (digits.length == 6 && state.hasPairing && !state.busy) {
            triggerPairAndConnect(codeOverride = digits, activity = activity)
        }
    }

    fun onConnectPortChanged(raw: String) {
        _uiState.update { it.copy(connectPort = raw.filter(Char::isDigit).take(5)) }
    }

    fun onPairPortChanged(raw: String) {
        _uiState.update { it.copy(pairPort = raw.filter(Char::isDigit).take(5)) }
    }

    fun onPairCodeChanged(raw: String) {
        _uiState.update { it.copy(pairCode = raw.filter(Char::isDigit).take(6)) }
    }

    fun toggleAdvanced() {
        _uiState.update { it.copy(showAdvanced = !it.showAdvanced) }
    }

    fun onOpenWirelessSettings() {
        _uiState.update { it.copy(error = null) }
        if (!openWirelessSettings()) {
            _uiState.update { it.copy(error = "无法打开系统设置。") }
        }
    }

    fun onStartPairingNotification(activity: Activity? = activityRef?.get()) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(error = null, progress = null) }
        runCatching {
            val started = adbGateway.startPairingNotification(activity)
            val snap = adbGateway.getDiscoveryStatus()
            if (!started) {
                _uiState.update {
                    it.copy(
                        discovery = snap,
                        progress = "请先允许通知权限，再点一次即可在通知栏输入 6 位码。",
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        discovery = snap,
                        progress = "已开启通知栏配对：进入「使用配对码配对设备」后下拉通知栏输入。",
                    )
                }
                openWirelessSettings()
            }
        }.onFailure { err ->
            _uiState.update { it.copy(error = err.message ?: "启动通知栏配对失败。") }
        }
    }

    fun triggerPairAndConnect(codeOverride: String? = null, activity: Activity? = activityRef?.get()) {
        if (_uiState.value.busy) return
        val code = (codeOverride ?: _uiState.value.autoPairCode).trim()
        if (!SIX_DIGIT_CODE.matches(code)) {
            _uiState.update { it.copy(error = "请输入 6 位数字配对码。") }
            return
        }
        operationJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, progress = "正在配对并开启手机分身…") }
            try {
                var latest = adbGateway.getDiscoveryStatus()
                repeat(5) {
                    if (latest.pairingPort <= 0) {
                        delay(discoveryRetryDelayMs)
                        latest = adbGateway.getDiscoveryStatus()
                    }
                }
                _uiState.update { it.copy(discovery = latest) }
                if (latest.pairingPort <= 0) {
                    _uiState.update {
                        it.copy(
                            error = "未检测到配对弹窗，请先在下方点「使用配对码配对设备」。",
                            progress = null,
                        )
                    }
                    return@launch
                }
                adbGateway.pairAuto(code)
                _uiState.update {
                    it.copy(autoPairCode = "", discovery = adbGateway.getDiscoveryStatus())
                }
                connectAndStartDisplay(afterPair = true, activity = activity)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        error = e.message ?: "配对失败，请确认 6 位码正确且弹窗未关闭。",
                        progress = null,
                    )
                }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    fun triggerOneTapConnect(activity: Activity? = activityRef?.get()) {
        if (_uiState.value.busy) return
        operationJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            try {
                connectAndStartDisplay(afterPair = false, activity = activity)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        error = e.message ?: "开启失败。首次使用请先在上方输入 6 位配对码。",
                        progress = null,
                    )
                }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    fun triggerManualPair(activity: Activity? = activityRef?.get()) {
        if (_uiState.value.busy) return
        val state = _uiState.value
        val portNum = state.pairPort.trim().toIntOrNull()
        val cleanCode = state.pairCode.trim()
        if (portNum == null || portNum !in 1..65535 || !SIX_DIGIT_CODE.matches(cleanCode)) {
            _uiState.update { it.copy(error = "请输入有效配对端口和 6 位数字配对码。") }
            return
        }
        operationJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, progress = "正在配对…") }
            try {
                adbGateway.pair(portNum, cleanCode)
                _uiState.update {
                    it.copy(
                        pairCode = "",
                        discovery = adbGateway.getDiscoveryStatus(),
                        progress = "配对成功，正在开启…",
                    )
                }
                connectAndStartDisplay(afterPair = true, activity = activity)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(error = e.message ?: "配对失败，请核对端口与配对码。", progress = null)
                }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    private fun refreshDiscoverySnapshot() {
        val snap = adbGateway.getDiscoveryStatus()
        _uiState.update { it.copy(discovery = snap) }
        val current = _uiState.value
        if (current.awaitingConnectPort && snap.connectPort > 0 && !current.busy) {
            triggerAutoReconnectAfterMdnsWakeup()
        }
    }

    private fun triggerAutoReconnectAfterMdnsWakeup() {
        if (_uiState.value.busy) return
        val activity = activityRef?.get()
        operationJob = viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            try {
                connectAndStartDisplay(afterPair = true, activity = activity)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(error = e.message ?: "自动连接失败，请手动输入 5 位端口。", progress = null)
                }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun connectAndStartDisplay(afterPair: Boolean, activity: Activity?): Boolean {
        val backend = adbGateway.getBackendStatus()
        if (!backend.running) {
            val adbStatus = adbGateway.getStatusSnapshot()
            if (!adbStatus.connected) {
                val validManualPort = _uiState.value.connectPort.trim().toIntOrNull()?.takeIf { it in 1..65535 }
                var latest = adbGateway.getDiscoveryStatus()
                if (validManualPort == null && latest.connectPort <= 0) {
                    repeat(4) {
                        if (latest.connectPort <= 0) {
                            delay(discoveryRetryDelayMs)
                            latest = adbGateway.getDiscoveryStatus()
                        }
                    }
                }
                _uiState.update { it.copy(discovery = latest) }

                val maxAttempts = if (afterPair) 3 else 1
                var connected = false
                var lastErr: Throwable? = null

                for (round in 0 until maxAttempts) {
                    try {
                        if (validManualPort != null) {
                            _uiState.update {
                                it.copy(
                                    progress = if (round == 0) "正在连接本机权限…" else "等待系统生效，正在自动重连…",
                                )
                            }
                            adbGateway.connect(validManualPort)
                            connected = true
                            break
                        } else {
                            _uiState.update {
                                it.copy(
                                    progress = if (round == 0) {
                                        "正在连接本机权限…"
                                    } else {
                                        "等待系统生效，正在自动重连（${round + 1}/$maxAttempts）…"
                                    },
                                )
                            }
                            adbGateway.connectAuto()
                            connected = true
                            break
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Throwable) {
                        lastErr = e
                        val code = (e as? AdbOperationException)?.code
                        if (validManualPort == null && code == "E_ADB_NO_CONNECT_SERVICE") {
                            _uiState.update {
                                it.copy(awaitingConnectPort = true, progress = null, error = null)
                            }
                            return false
                        }
                        if (round + 1 < maxAttempts) {
                            _uiState.update { it.copy(progress = "配对已生效，等待系统载入密钥后自动重试…") }
                            delay(reconnectBaseDelayMs + round * reconnectStepDelayMs)
                            _uiState.update { it.copy(discovery = adbGateway.getDiscoveryStatus()) }
                        }
                    }
                }

                if (!connected) {
                    if (afterPair && validManualPort == null) {
                        _uiState.update {
                            it.copy(awaitingConnectPort = true, progress = null, error = null)
                        }
                        return false
                    }
                    throw lastErr ?: IllegalStateException(
                        "未能连上无线调试端口，请核对下方「IP 地址和端口」后的 5 位数字。",
                    )
                }
            }
            _uiState.update { it.copy(progress = "正在启动后台服务…") }
            adbGateway.startBackend()
        }
        _uiState.update { it.copy(awaitingConnectPort = false, progress = "正在开启后台手机分身…") }
        val display = adbGateway.createDemoDisplay()
        readinessRefresher()
        _uiState.update { it.copy(progress = "手机分身已就绪") }
        if (isInMultiWindow(activity)) {
            val exitedViaShell = runCatching { adbGateway.exitSplitScreenToFullscreen() }.getOrDefault(false)
            if (!exitedViaShell) {
                exitSplitScreenFallback(activity)
            }
        }
        _effects.send(WirelessSetupEffect.Ready(display.displayId))
        return true
    }

    override fun onCleared() {
        stopDiscoveryObserving()
        operationJob?.cancel()
        super.onCleared()
    }

    companion object {
        private val SIX_DIGIT_CODE = Regex("^[0-9]{6}$")
    }
}
