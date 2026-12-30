package io.github.kkkhs.pocketrun.ui

import android.app.Activity
import android.os.Build
import android.os.Process
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.AdbDiscoveryUiSnapshot
import io.github.kkkhs.pocketrun.AdbOperationException
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.PrivilegedBackendController
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WirelessSetupSheet(
    runtime: PocketRunRuntime,
    activity: Activity?,
    onDismiss: () -> Unit,
    onReady: (Int) -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var discovery by remember { mutableStateOf(runtime.adb.getDiscoveryStatus()) }
    var autoPairCode by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var connectPort by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var awaitingConnectPort by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        runtime.adb.startDiscovery()
        onDispose {
            runtime.adb.stopDiscovery()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            discovery = runtime.adb.getDiscoveryStatus()
            delay(1000)
        }
    }

    suspend fun connectAndStartDisplay(afterPair: Boolean = false): Boolean {
        val backend = runtime.adb.getBackendStatus()
        if (!backend.running) {
            val adbStatus = runtime.adb.getStatusSnapshot()
            if (!adbStatus.connected) {
                val validManualPort = connectPort.trim().toIntOrNull()?.takeIf { it in 1..65535 }
                var latest = runtime.adb.getDiscoveryStatus()
                if (validManualPort == null && latest.connectPort <= 0) {
                    repeat(4) {
                        if (latest.connectPort <= 0) {
                            delay(400)
                            latest = runtime.adb.getDiscoveryStatus()
                        }
                    }
                }
                discovery = latest

                val maxAttempts = if (afterPair) 3 else 1
                var connected = false
                var lastErr: Throwable? = null

                for (round in 0 until maxAttempts) {
                    try {
                        if (validManualPort != null) {
                            progress = if (round == 0) "正在连接本机权限…" else "等待系统生效，正在自动重连…"
                            runtime.adb.connect(validManualPort)
                            connected = true
                            break
                        } else {
                            progress = if (round == 0) {
                                "正在连接本机权限…"
                            } else {
                                "等待系统生效，正在自动重连（${round + 1}/$maxAttempts）…"
                            }
                            runtime.adb.connectAuto()
                            connected = true
                            break
                        }
                    } catch (e: Throwable) {
                        lastErr = e
                        val code = (e as? AdbOperationException)?.code
                        if (validManualPort == null && code == "E_ADB_NO_CONNECT_SERVICE") {
                            awaitingConnectPort = true
                            progress = null
                            error = null
                            return false
                        }
                        if (round + 1 < maxAttempts) {
                            progress = "配对已生效，等待系统载入密钥后自动重试…"
                            delay(650L + round * 300L)
                            discovery = runtime.adb.getDiscoveryStatus()
                        }
                    }
                }

                if (!connected) {
                    if (afterPair && validManualPort == null) {
                        awaitingConnectPort = true
                        progress = null
                        error = null
                        return false
                    }
                    throw lastErr ?: IllegalStateException("未能连上无线调试端口，请核对下方「IP 地址和端口」后的 5 位数字。")
                }
            }
            progress = "正在启动后台服务…"
            runtime.adb.startBackend()
        }
        awaitingConnectPort = false
        progress = "正在开启后台手机分身…"
        val display = runtime.adb.createDemoDisplay()
        runtime.agent.refreshReadiness()
        progress = "手机分身已就绪"
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInMultiWindowMode) {
            val exitedViaShell = runCatching { runtime.adb.exitSplitScreenToFullscreen() }.getOrDefault(false)
            if (!exitedViaShell) {
                runtime.agent.exitSplitScreenIfNeeded(activity)
            }
        }
        onReady(display.displayId)
        onDismiss()
        return true
    }

    // Auto-connect the instant user toggles Wireless Debugging OFF -> ON after Android 13 mdnsd slept.
    LaunchedEffect(awaitingConnectPort, discovery.connectPort, busy) {
        if (awaitingConnectPort && discovery.connectPort > 0 && !busy) {
            busy = true
            error = null
            try {
                connectAndStartDisplay(afterPair = true)
            } catch (e: Throwable) {
                error = e.message ?: "自动连接失败，请手动输入 5 位端口。"
                progress = null
            } finally {
                busy = false
            }
        }
    }

    fun triggerPairAndConnect(codeOverride: String? = null) {
        if (busy) return
        val code = (codeOverride ?: autoPairCode).trim()
        if (!Regex("^[0-9]{6}$").matches(code)) {
            error = "请输入 6 位数字配对码。"
            return
        }
        scope.launch {
            busy = true
            error = null
            progress = "正在配对并开启手机分身…"
            try {
                var latest = runtime.adb.getDiscoveryStatus()
                repeat(5) {
                    if (latest.pairingPort <= 0) {
                        delay(400)
                        latest = runtime.adb.getDiscoveryStatus()
                    }
                }
                discovery = latest
                if (latest.pairingPort <= 0) {
                    error = "未检测到配对弹窗，请先在下方点「使用配对码配对设备」。"
                    progress = null
                    return@launch
                }
                runtime.adb.pairAuto(code)
                autoPairCode = ""
                discovery = runtime.adb.getDiscoveryStatus()
                connectAndStartDisplay(afterPair = true)
            } catch (e: Throwable) {
                error = e.message ?: "配对失败，请确认 6 位码正确且弹窗未关闭。"
                progress = null
            } finally {
                busy = false
            }
        }
    }

    fun triggerOneTapConnect() {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                connectAndStartDisplay(afterPair = false)
            } catch (e: Throwable) {
                error = e.message ?: "开启失败。首次使用请先在上方输入 6 位配对码。"
                progress = null
            } finally {
                busy = false
            }
        }
    }

    fun triggerManualPair() {
        if (busy) return
        val portNum = pairPort.trim().toIntOrNull()
        val cleanCode = pairCode.trim()
        if (portNum == null || portNum !in 1..65535 || !Regex("^[0-9]{6}$").matches(cleanCode)) {
            error = "请输入有效配对端口和 6 位数字配对码。"
            return
        }
        scope.launch {
            busy = true
            error = null
            progress = "正在配对…"
            try {
                runtime.adb.pair(portNum, cleanCode)
                pairCode = ""
                discovery = runtime.adb.getDiscoveryStatus()
                progress = "配对成功，正在开启…"
                connectAndStartDisplay(afterPair = true)
            } catch (e: Throwable) {
                error = e.message ?: "配对失败，请核对端口与配对码。"
                progress = null
            } finally {
                busy = false
            }
        }
    }

    val hasConnect = discovery.connectPort > 0
    val hasPairing = discovery.pairingPort > 0
    val wirelessDetected = hasConnect || hasPairing

    val inSplitScreen = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInMultiWindowMode == true
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        modifier = if (inSplitScreen) Modifier.statusBarsPadding() else Modifier,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "开启手机分身",
                        color = colors.text,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "分屏开「无线调试」，填 6 位码自动连",
                        color = colors.muted,
                        fontSize = 13.sp,
                    )
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            // Status row + split-screen Settings button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceAlt)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (wirelessDetected) colors.online else colors.accent),
                )
                Text(
                    text = when {
                        hasPairing -> "已检测到配对窗口"
                        hasConnect -> "系统「无线调试」已就绪"
                        else -> "先开启系统「无线调试」"
                    },
                    color = colors.text,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (wirelessDetected) colors.surface else colors.accent)
                        .clickable {
                            error = null
                            if (!runtime.agent.openWirelessDebuggingSettings()) {
                                error = "无法打开系统设置。"
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = if (wirelessDetected) "分屏设置" else "去开启",
                        color = if (wirelessDetected) colors.accent else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ChevronIcon(
                        color = if (wirelessDetected) colors.accent else Color.White,
                        direction = "right",
                        size = 11.dp,
                    )
                }
            }

            // Instant Android 13 post-pair recovery card when mdnsd slept
            if (awaitingConnectPort && !hasConnect) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.accentSoft)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors.online))
                        Text(
                            text = "配对已成功！再获取一次连接端口即可",
                            color = colors.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "在下方将「无线调试」关掉再重开即可自动秒连；或直接填下方「IP 地址和端口」冒号后的 5 位数字：",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompactDigitInput(
                            value = connectPort,
                            onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                            placeholder = "5 位连接端口",
                            colors = colors,
                            bg = colors.surface,
                            onDone = ::triggerOneTapConnect,
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            label = if (busy) "连接中…" else "立即连接",
                            bg = colors.accent,
                            fg = Color.White,
                            enabled = !busy,
                            onClick = ::triggerOneTapConnect,
                        )
                    }
                }
            }

            // 6-digit pairing box (auto-submits on 6th digit when pairing dialog is active)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (hasPairing) colors.accentSoft else colors.surfaceAlt)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (hasPairing) colors.online else colors.muted),
                    )
                    Text(
                        text = if (hasPairing) "输入下方弹窗中的 6 位配对码" else "首次开启 · 点「使用配对码」后输入",
                        color = colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactDigitInput(
                        value = autoPairCode,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit).take(6)
                            autoPairCode = digits
                            if (digits.length == 6 && hasPairing && !busy) {
                                triggerPairAndConnect(digits)
                            }
                        },
                        placeholder = "6 位配对码",
                        colors = colors,
                        bg = colors.surface,
                        onDone = { triggerPairAndConnect() },
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        label = if (busy) "连接中…" else "配对并开启",
                        bg = if (hasPairing) colors.accent else colors.surface,
                        fg = if (hasPairing) Color.White else colors.accent,
                        enabled = !busy,
                        onClick = { triggerPairAndConnect() },
                    )
                }
            }

            // 1-tap reconnect button for returning users (also works when mdnsd slept via remembered port!)
            if (hasConnect) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (hasPairing) colors.surfaceAlt else colors.accentSoft)
                        .clickable(enabled = !busy, onClick = ::triggerOneTapConnect)
                        .padding(vertical = 14.dp),
                ) {
                    Text(
                        text = if (busy) "正在开启…" else "已配对过？直接开启分身",
                        color = if (hasPairing) colors.text else colors.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (progress != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(progress!!, color = colors.accent, fontSize = 13.sp)
                }
            }
            val pairedNotice = discovery.pairingMessage.takeIf { discovery.pairingState == "paired" }
            if (pairedNotice != null && progress == null) {
                Text(pairedNotice, color = colors.online, fontSize = 13.sp)
            }
            val displayError = error ?: discovery.pairingMessage.takeIf { discovery.pairingState == "error" }
            if (displayError != null) {
                Text(displayError, color = colors.danger, fontSize = 13.sp)
            }

            // Quiet manual fallback
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(vertical = 4.dp),
            ) {
                Text("无法分屏或手动连接", color = colors.muted, fontSize = 13.sp)
                Spacer(Modifier.width(4.dp))
                ChevronIcon(
                    color = colors.muted,
                    direction = if (showAdvanced) "up" else "down",
                    size = 11.dp,
                )
            }

            if (showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "分屏提示：从最近任务长按 PocketRun 图标选分屏",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceAlt)
                            .clickable(enabled = !busy) {
                                error = null
                                progress = null
                                runCatching {
                                    val started = runtime.adb.startPairingNotification(activity)
                                    discovery = runtime.adb.getDiscoveryStatus()
                                    if (!started) {
                                        progress = "请先允许通知权限，再点一次即可在通知栏输入 6 位码。"
                                    } else {
                                        progress = "已开启通知栏配对：进入「使用配对码配对设备」后下拉通知栏输入。"
                                        runtime.agent.openWirelessDebuggingSettings()
                                    }
                                }.onFailure {
                                    error = it.message ?: "启动通知栏配对失败。"
                                }
                            }
                            .padding(vertical = 12.dp),
                    ) {
                        Text(
                            text = "使用通知栏输入配对码",
                            color = colors.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompactDigitInput(
                            value = connectPort,
                            onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                            placeholder = "连接端口",
                            colors = colors,
                            bg = colors.surfaceAlt,
                            onDone = ::triggerOneTapConnect,
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            label = "连接",
                            bg = colors.accentSoft,
                            fg = colors.accent,
                            enabled = !busy,
                            onClick = ::triggerOneTapConnect,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompactDigitInput(
                            value = pairPort,
                            onValueChange = { pairPort = it.filter(Char::isDigit).take(5) },
                            placeholder = "配对端口",
                            colors = colors,
                            bg = colors.surfaceAlt,
                            onDone = {},
                            modifier = Modifier.weight(1f),
                        )
                        CompactDigitInput(
                            value = pairCode,
                            onValueChange = { pairCode = it.filter(Char::isDigit).take(6) },
                            placeholder = "6 位配对码",
                            colors = colors,
                            bg = colors.surfaceAlt,
                            onDone = ::triggerManualPair,
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            label = "配对",
                            bg = colors.surfaceAlt,
                            fg = colors.text,
                            enabled = !busy,
                            onClick = ::triggerManualPair,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Zero-disk-roundtrip live Virtual Display Bottom Sheet.
 * Streams RAM Bitmaps directly from PrivilegedBackendController with SHA-256 frame deduplication
 * (zero flicker, zero temp file writes) and supports direct 1:1 touch/swipe/text injection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VirtualDisplaySheet(
    runtime: PocketRunRuntime,
    displayId: Int,
    agentActive: Boolean,
    onStopAgent: () -> Unit,
    onDismiss: () -> Unit,
    onReleased: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var liveFrame by remember { mutableStateOf<PrivilegedBackendController.LiveFrame?>(null) }
    var busy by remember { mutableStateOf(false) }
    var inputOpen by remember { mutableStateOf(false) }
    var textToSend by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var frameBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var ripplePoint by remember { mutableStateOf<Offset?>(null) }
    val rippleProgress = remember { Animatable(0f) }
    var manualRefreshTick by remember { mutableIntStateOf(0) }

    fun showRipple(point: Offset) {
        ripplePoint = point
        scope.launch {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, animationSpec = tween(360))
            ripplePoint = null
        }
    }

    suspend fun refreshFrame(silent: Boolean) {
        if (!silent) {
            busy = true
            error = null
        }
        try {
            liveFrame = runtime.adb.captureLiveFrame(displayId)
        } catch (e: Throwable) {
            if (!silent) error = e.message ?: "无法刷新画面。"
        } finally {
            if (!silent) busy = false
        }
    }

    // Continuous zero-disk RAM streaming loop while sheet is open.
    LaunchedEffect(displayId, inputOpen, manualRefreshTick) {
        while (true) {
            if (!inputOpen && !busy) {
                runCatching { liveFrame = runtime.adb.captureLiveFrame(displayId) }
            }
            delay(if (agentActive) 350L else 700L)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors.online))
                        Text("后台手机分身", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.onlineSoft)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("零落盘实时画面", color = colors.online, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "直接点击或滑动画面即可手动接管，不打扰主屏",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                    )
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (agentActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("AI 正在此分身执行任务", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "暂停 AI",
                        color = colors.danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onStopAgent)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (error != null) {
                Text(error!!, color = colors.danger, fontSize = 12.5.sp)
            }

            // Interactive 720x1280 live screen canvas
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (inputOpen) 260.dp else 520.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .aspectRatio(720f / 1280f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF0E1422))
                        .onSizeChanged { frameBoxSize = it }
                        .pointerInput(displayId, frameBoxSize) {
                            detectTapGestures { offset ->
                                if (frameBoxSize.width <= 0 || frameBoxSize.height <= 0) return@detectTapGestures
                                showRipple(offset)
                                val vx = ((offset.x / frameBoxSize.width) * 720f).roundToInt().coerceIn(0, 719)
                                val vy = ((offset.y / frameBoxSize.height) * 1280f).roundToInt().coerceIn(0, 1279)
                                scope.launch {
                                    runCatching {
                                        runtime.adb.injectAppTap(displayId, vx, vy)
                                        delay(140)
                                        refreshFrame(silent = true)
                                    }.onFailure { error = it.message }
                                }
                            }
                        }
                        .pointerInput(displayId, frameBoxSize) {
                            var startPos = Offset.Zero
                            var endPos = Offset.Zero
                            var startTime = 0L
                            detectDragGestures(
                                onDragStart = { offset ->
                                    startPos = offset
                                    endPos = offset
                                    startTime = System.currentTimeMillis()
                                },
                                onDrag = { change, _ ->
                                    endPos = change.position
                                },
                                onDragEnd = {
                                    if (frameBoxSize.width <= 0 || frameBoxSize.height <= 0) return@detectDragGestures
                                    val dist = hypot((endPos.x - startPos.x).toDouble(), (endPos.y - startPos.y).toDouble())
                                    if (dist < 18.0) return@detectDragGestures
                                    val x1 = ((startPos.x / frameBoxSize.width) * 720f).roundToInt().coerceIn(0, 719)
                                    val y1 = ((startPos.y / frameBoxSize.height) * 1280f).roundToInt().coerceIn(0, 1279)
                                    val x2 = ((endPos.x / frameBoxSize.width) * 720f).roundToInt().coerceIn(0, 719)
                                    val y2 = ((endPos.y / frameBoxSize.height) * 1280f).roundToInt().coerceIn(0, 1279)
                                    val dur = (System.currentTimeMillis() - startTime).toInt().coerceIn(140, 900)
                                    scope.launch {
                                        runCatching {
                                            runtime.adb.injectAppSwipe(displayId, x1, y1, x2, y2, dur)
                                            delay(160)
                                            refreshFrame(silent = true)
                                        }.onFailure { error = it.message }
                                    }
                                },
                            )
                        },
                ) {
                    val bitmap = liveFrame?.bitmap
                    if (bitmap != null && !bitmap.isRecycled) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "手机分身实时画面",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CircularProgressIndicator(color = Color(0xFF60A5FA), strokeWidth = 2.5.dp)
                    }
                    val rp = ripplePoint
                    if (rp != null) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val p = rippleProgress.value
                            drawCircle(
                                color = Color(0xFF60A5FA).copy(alpha = (1f - p) * 0.7f),
                                radius = 14f + p * 44f,
                                center = rp,
                                style = Stroke(width = 4f),
                            )
                        }
                    }
                }
            }

            if (inputOpen) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactTextInput(
                        value = textToSend,
                        onValueChange = { textToSend = it.take(256) },
                        placeholder = "输入要发送到分身的文字…",
                        colors = colors,
                        bg = colors.surfaceAlt,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        label = "发送",
                        bg = colors.accent,
                        fg = Color.White,
                        enabled = !busy && textToSend.isNotBlank(),
                        onClick = {
                            val content = textToSend.trim()
                            if (content.isEmpty()) return@PillButton
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    runtime.adb.injectAppText(displayId, content)
                                    textToSend = ""
                                    inputOpen = false
                                    delay(160)
                                    refreshFrame(silent = true)
                                } catch (e: Throwable) {
                                    error = e.message ?: "输入失败。"
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    )
                }
            }

            // Bottom quick control dock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DockActionChip(
                    label = "返回",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { BackArrowIcon(colors.text, 14.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            runCatching {
                                runtime.adb.injectAppKey(displayId, "BACK")
                                delay(160)
                                refreshFrame(silent = true)
                            }.onFailure { error = it.message }
                        }
                    },
                )
                DockActionChip(
                    label = "主页",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { HomeIcon(colors.text, 14.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            runCatching {
                                runtime.adb.injectAppKey(displayId, "HOME")
                                delay(160)
                                refreshFrame(silent = true)
                            }.onFailure { error = it.message }
                        }
                    },
                )
                DockActionChip(
                    label = "输入",
                    bg = if (inputOpen) colors.accentSoft else colors.surfaceAlt,
                    fg = if (inputOpen) colors.accent else colors.text,
                    modifier = Modifier.weight(1f),
                    onClick = { inputOpen = !inputOpen },
                )
                DockActionChip(
                    label = "刷新",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { RefreshIcon(colors.text, 13.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = {
                        manualRefreshTick++
                        scope.launch { refreshFrame(silent = false) }
                    },
                )
                DockActionChip(
                    label = "关闭",
                    bg = colors.dangerSoft,
                    fg = colors.danger,
                    modifier = Modifier.weight(0.95f),
                    onClick = {
                        scope.launch {
                            busy = true
                            runCatching {
                                runtime.adb.releaseDisplay()
                                runtime.agent.refreshReadiness()
                                onReleased()
                                onDismiss()
                            }.onFailure {
                                error = it.message ?: "关闭分身失败。"
                                busy = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtifactSheet(
    runtime: PocketRunRuntime,
    filePath: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var content by remember { mutableStateOf("") }
    var bytes by remember { mutableIntStateOf(0) }
    var editMode by remember { mutableStateOf(!filePath.endsWith(".md")) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(filePath) {
        loading = true
        error = null
        notice = null
        runCatching { runtime.agent.readWorkspaceFile(filePath) }
            .onSuccess {
                content = it.content
                bytes = it.bytes
            }
            .onFailure { error = it.message ?: "读取文件失败。" }
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(filePath, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("我的文件 · ${formatByteSize(bytes.toLong())}", color = colors.muted, fontSize = 12.5.sp)
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            // Segmented mode toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp),
            ) {
                listOf("阅读视图" to false, "编辑内容" to true).forEach { (label, isEdit) ->
                    val selected = editMode == isEdit
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.surface else Color.Transparent)
                            .clickable { editMode = isEdit }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.text else colors.muted,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            if (error != null) Text(error!!, color = colors.danger, fontSize = 13.sp)
            if (notice != null) Text(notice!!, color = colors.accent, fontSize = 13.sp)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    loading -> CircularProgressIndicator(color = colors.accent, modifier = Modifier.align(Alignment.Center))
                    !editMode -> MarkdownView(
                        text = content,
                        onCopyCode = {
                            runtime.agent.copyToClipboard(it)
                            onCopied()
                        },
                    )
                    else -> BasicTextField(
                        value = content,
                        onValueChange = { content = it },
                        textStyle = TextStyle(
                            color = colors.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceAlt)
                            .padding(14.dp),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    label = "复制全文",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = {
                        runtime.agent.copyToClipboard(content)
                        notice = "已复制到剪贴板"
                        onCopied()
                    },
                )
                PillButton(
                    label = "分享",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = {
                        runtime.agent.shareText(null, content)
                    },
                )
                if (editMode) {
                    PillButton(
                        label = if (saving) "保存中…" else "保存",
                        bg = colors.accentSoft,
                        fg = colors.accent,
                        enabled = !saving,
                        onClick = {
                            scope.launch {
                                saving = true
                                error = null
                                notice = null
                                runCatching { runtime.agent.writeWorkspaceFile(filePath, content) }
                                    .onSuccess {
                                        bytes = it.bytes
                                        notice = "已保存"
                                    }
                                    .onFailure { error = it.message ?: "保存失败。" }
                                saving = false
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemorySheet(
    runtime: PocketRunRuntime,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val memory by runtime.agent.memory.collectAsState()
    var newNote by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("我的偏好记忆", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("已存 ${memory.notes.size}/8 条 · 对话时自动参考，随时可删改", color = colors.muted, fontSize = 12.sp)
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (error != null) Text(error!!, color = colors.danger, fontSize = 12.5.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactTextInput(
                    value = newNote,
                    onValueChange = { newNote = it.take(120) },
                    placeholder = "例如：回复尽量简短、优先使用中文表格…",
                    colors = colors,
                    bg = colors.surfaceAlt,
                    modifier = Modifier.weight(1f),
                )
                PillButton(
                    label = "添加",
                    bg = colors.accentSoft,
                    fg = colors.accent,
                    enabled = !busy && newNote.isNotBlank(),
                    onClick = {
                        val trimmed = newNote.trim()
                        if (trimmed.isEmpty()) return@PillButton
                        scope.launch {
                            busy = true
                            error = null
                            val nextId = ""
                            runCatching { runtime.agent.saveMemoryNote(nextId, trimmed) }
                                .onSuccess { newNote = "" }
                                .onFailure { error = it.message ?: "保存记忆失败（请检查条数或长度上限）。" }
                            busy = false
                        }
                    },
                )
            }

            if (memory.notes.isEmpty()) {
                Text(
                    text = "暂无记忆笔记。对话中提到你的称呼、兴趣或回复风格时，PocketRun 会自动记住，也可以在这里手动添加。",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    memory.notes.forEach { note ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceAlt)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = note.text,
                                color = colors.text,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            runCatching { runtime.agent.deleteMemoryNote(note.id) }
                                                .onFailure { error = it.message }
                                            busy = false
                                        }
                                    }
                                    .padding(6.dp),
                            ) {
                                TrashIcon(colors.muted, 15.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelQuickSwitcherSheet(
    runtime: PocketRunRuntime,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val profiles by runtime.agent.modelProfiles.collectAsState()
    val developerMode by runtime.agent.developerMode.collectAsState()
    var switching by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("切换模型", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (profiles.isEmpty()) {
                Text("尚未保存模型配置，请前往「设置与模型」添加。", color = colors.muted, fontSize = 13.5.sp)
            } else {
                profiles.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (profile.active) colors.accentSoft else colors.surfaceAlt)
                            .clickable(enabled = !switching) {
                                scope.launch {
                                    switching = true
                                    runCatching { runtime.agent.activateModelProfile(profile.id) }
                                    switching = false
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name.ifBlank { profile.settings.model },
                                color = if (profile.active) colors.accent else colors.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (developerMode) {
                                    "${profile.settings.model} · ${profile.settings.protocol.wireName.uppercase()}"
                                } else {
                                    consumerProfileSubtitle(profile.settings.model)
                                },
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                        }
                        if (profile.active) {
                            CheckIcon(colors.accent, 16.dp)
                        }
                    }
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .clickable {
                        onDismiss()
                        onOpenSettings()
                    }
                    .padding(vertical = 12.dp),
            ) {
                Text("管理全部模型与 API Key ›", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerToolsSheet(
    runtime: PocketRunRuntime,
    includeMemory: Boolean,
    onToggleMemory: (Boolean) -> Unit,
    onPickGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onOpenLiveScreen: () -> Unit = {},
    onOpenFiles: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenMemory: () -> Unit,
    onLaunchQuickPopup: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val files by runtime.agent.workspaceFiles.collectAsState()
    val memory by runtime.agent.memory.collectAsState()
    val approvalMode by runtime.agent.approvalMode.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("工具与上下文", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            val scheduledTasks by runtime.agent.scheduledTasks.collectAsState()
            val inboxItems by runtime.agent.inboxItems.collectAsState()
            val a11yState by runtime.agent.accessibilityState.collectAsState()
            val liveState by runtime.liveScreen.state.collectAsState()
            val enabledScheduled = scheduledTasks.count { it.enabled }
            val unreadInbox = inboxItems.count { it.status == io.github.kkkhs.pocketrun.taskhost.InboxItemStatus.UNREAD }
            val pendingInbox = inboxItems.count { it.status != io.github.kkkhs.pocketrun.taskhost.InboxItemStatus.DONE }

            // Hero Realtime Live Screen entry (zero-ADB accessibility screen control)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .clickable {
                        onDismiss()
                        onOpenLiveScreen()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                PhoneScreenIcon(colors.accent, 20.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text("实时语音看屏控机", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = when {
                            liveState.active -> "运行中 · ${liveState.stageLabel}"
                            a11yState.connected -> "无障碍已就绪 · 边聊边看当前屏自动操作"
                            else -> "免无线调试 · 悬浮字幕窗 + 蓝色操作指针"
                        },
                        color = if (liveState.active || a11yState.connected) colors.accent else colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                ChevronIcon(colors.accent, "right", 13.dp)
            }

            // Visual multimodal quick actions (Gallery & Camera)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ToolActionTile(
                    title = "相册选图",
                    subtitle = "识图、翻译、提取文字",
                    icon = { ImageIcon(colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onPickGallery()
                    },
                )
                ToolActionTile(
                    title = "拍照识图",
                    subtitle = "拍票据、菜单、题目",
                    icon = { CameraIcon(colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onTakePhoto()
                    },
                )
            }

            // 2x2 flagship action tiles + Mission Control quick entry
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ToolActionTile(
                    title = "今日动态与定时",
                    subtitle = when {
                        unreadInbox > 0 -> "$unreadInbox 条未读 · $enabledScheduled 个定时"
                        pendingInbox > 0 -> "$pendingInbox 项待处理 · $enabledScheduled 个定时"
                        enabledScheduled > 0 -> "$enabledScheduled 个定时助手运行中"
                        else -> "简报收件箱与定时任务"
                    },
                    icon = { InboxIcon(if (pendingInbox > 0 || enabledScheduled > 0) colors.online else colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onOpenTasks()
                    },
                )
                ToolActionTile(
                    title = "我的文件",
                    subtitle = "${files.size} 个私有文件",
                    icon = { FolderIcon(colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onOpenFiles()
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ToolActionTile(
                    title = "偏好记忆",
                    subtitle = if (memory.notes.isEmpty()) "点击添加偏好" else "已存 ${memory.notes.size} 条",
                    icon = { MemoryDotIcon(colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onOpenMemory()
                    },
                )
                ToolActionTile(
                    title = "悬浮快捷窗",
                    subtitle = "磁贴 / 小组件 / 分享直达",
                    icon = { GridAppsIcon(colors.accent, 18.dp) },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onLaunchQuickPopup()
                    },
                )
            }

            // Include memory toggle row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .clickable { onToggleMemory(!includeMemory) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("对话附带个人偏好记忆", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("开启后自动将已保存的偏好附带给大模型", color = colors.muted, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (includeMemory) colors.accent else colors.border)
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (includeMemory) "已开启" else "未开启",
                        color = if (includeMemory) Color.White else colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Approval mode segmented selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("工具审批策略", color = colors.muted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .padding(3.dp),
                ) {
                    listOf(
                        "默认确认" to io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode.ASK_SENSITIVE,
                        "日常免批" to io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode.AUTO_SAFE,
                        "全自动" to io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode.TURBO,
                    ).forEach { (label, mode) ->
                        val selected = approvalMode == mode
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) colors.surface else Color.Transparent)
                                .clickable { runtime.agent.setApprovalMode(mode) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (selected) colors.accent else colors.muted,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            Text(
                text = "小技巧：可在系统控制中心添加「PocketRun」快捷磁贴、桌面添加快捷输入条，或在任意 App 将文字或图片「分享 → PocketRun」弹窗直达；后台运行期间下拉通知栏即可看进度并直接审批。",
                color = colors.muted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun ToolActionTile(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    colors: PocketRunColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceAlt)
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.surface),
        ) {
            icon()
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsSheet(
    runtime: PocketRunRuntime,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val readiness by runtime.agent.readiness.collectAsState()
    val adbStatus by runtime.adb.status.collectAsState()
    val backendInfo by runtime.adb.backendInfo.collectAsState()
    var preparingLinux by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("纯原生内核诊断", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("纯原生 Android · Jetpack Compose", color = colors.muted, fontSize = 12.5.sp)
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceAlt)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiagRow("Android 版本", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", colors)
                DiagRow("设备型号 / ABI", "${Build.MODEL} · ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}", colors)
                DiagRow("应用 UID", Process.myUid().toString(), colors)
                DiagRow("无线 ADB", if (adbStatus.connected) "已连接 (UID ${adbStatus.uid})" else "未连接", colors)
                DiagRow("Shell 后端", if (backendInfo.running) "运行中 (PID ${backendInfo.pid}, UID ${backendInfo.uid})" else "未启动", colors)
                DiagRow(
                    "手机分身虚拟屏",
                    if (readiness.virtualDisplayReady) "已就绪 (display #${readiness.virtualDisplayId})" else "未开启",
                    colors,
                )
                DiagRow(
                    "无障碍直控",
                    if (readiness.accessibilityReady) "已就绪 (当前引擎: ${readiness.activeEngine.wireName})" else "未开启",
                    colors,
                )
                DiagRow("内置 Linux 沙箱", if (readiness.linuxReady) "已就绪 (${readiness.rootfsGeneration})" else "首次使用时自动准备", colors)
            }

            if (note != null) Text(note!!, color = colors.accent, fontSize = 12.5.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    label = if (preparingLinux) "准备中…" else "预初始化 Linux 沙箱",
                    bg = colors.accentSoft,
                    fg = colors.accent,
                    enabled = !preparingLinux,
                    onClick = {
                        scope.launch {
                            preparingLinux = true
                            note = null
                            runCatching { runtime.agent.prepareLinuxEnvironment() }
                                .onSuccess { note = "Linux 沙箱已就绪。" }
                                .onFailure { note = it.message ?: "当前设备或系统版本不支持内置 Linux 沙箱。" }
                            preparingLinux = false
                        }
                    },
                )
                PillButton(
                    label = "刷新状态",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = {
                        scope.launch {
                            runtime.agent.refreshReadiness()
                            runtime.adb.getBackendStatus()
                            note = "状态已刷新。"
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String, colors: PocketRunColors) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = colors.muted, fontSize = 13.sp)
        Text(value, color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SheetDragHandle(colors: PocketRunColors) {
    Box(
        modifier = Modifier
            .padding(top = 10.dp, bottom = 6.dp)
            .width(36.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(colors.border),
    )
}

@Composable
internal fun CircleCloseButton(colors: PocketRunColors, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(colors.surfaceAlt)
            .clickable(onClick = onClick),
    ) {
        CloseIcon(color = colors.muted, size = 13.dp)
    }
}

@Composable
internal fun PillButton(
    label: String,
    bg: Color,
    fg: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) bg else bg.copy(alpha = 0.5f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        Text(
            text = label,
            color = if (enabled) fg else fg.copy(alpha = 0.6f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DockActionChip(
    label: String,
    bg: Color,
    fg: Color,
    icon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(4.dp))
        }
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun CompactDigitInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
    bg: Color,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = colors.muted, fontSize = 14.5.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun CompactTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
    bg: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = colors.muted, fontSize = 14.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = colors.text, fontSize = 14.5.sp),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal fun formatByteSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}

private fun consumerProfileSubtitle(model: String): String = when {
    model.contains("flash", ignoreCase = true) || model.contains("mini", ignoreCase = true) ->
        "极速响应 · 日常对话、识图与联网"
    model.contains("max", ignoreCase = true) || model.contains("pro", ignoreCase = true) ||
        model.contains("reasoner", ignoreCase = true) || model.contains("opus", ignoreCase = true) ->
        "深度思考 · 适合复杂分析与长任务"
    model.contains("vl", ignoreCase = true) ->
        "视觉增强 · 擅长拍照与截图理解"
    else -> "智能通用模式"
}
