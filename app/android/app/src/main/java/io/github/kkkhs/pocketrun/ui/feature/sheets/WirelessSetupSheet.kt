package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.CompactDigitInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WirelessSetupSheet(
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    onDismiss: () -> Unit,
    onReady: (Int) -> Unit,
) {
    val viewModel: WirelessSetupViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(viewModel, activity) {
        viewModel.attachActivity(activity)
        viewModel.startDiscoveryObserving()
        onDispose {
            viewModel.stopDiscoveryObserving()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is WirelessSetupEffect.Ready -> {
                    viewModel.resetSession()
                    onReady(effect.displayId)
                    onDismiss()
                }
            }
        }
    }

    val handleDismiss = {
        viewModel.resetSession()
        onDismiss()
    }

    WirelessSetupSheetContent(
        state = state,
        inSplitScreen = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInMultiWindowMode == true,
        onDismiss = handleDismiss,
        onOpenWirelessSettings = viewModel::onOpenWirelessSettings,
        onConnectPortChange = viewModel::onConnectPortChanged,
        onAutoPairCodeChange = { viewModel.onAutoPairCodeChanged(it, activity) },
        onPairAndConnect = { viewModel.triggerPairAndConnect(activity = activity) },
        onOneTapConnect = { viewModel.triggerOneTapConnect(activity) },
        onToggleAdvanced = viewModel::toggleAdvanced,
        onStartPairingNotification = { viewModel.onStartPairingNotification(activity) },
        onPairPortChange = viewModel::onPairPortChanged,
        onPairCodeChange = viewModel::onPairCodeChanged,
        onManualPair = { viewModel.triggerManualPair(activity) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WirelessSetupSheetContent(
    state: WirelessSetupUiState,
    inSplitScreen: Boolean,
    onDismiss: () -> Unit,
    onOpenWirelessSettings: () -> Unit,
    onConnectPortChange: (String) -> Unit,
    onAutoPairCodeChange: (String) -> Unit,
    onPairAndConnect: () -> Unit,
    onOneTapConnect: () -> Unit,
    onToggleAdvanced: () -> Unit,
    onStartPairingNotification: () -> Unit,
    onPairPortChange: (String) -> Unit,
    onPairCodeChange: (String) -> Unit,
    onManualPair: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                    Text("开启手机分身", color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text("分屏开「无线调试」，填 6 位码自动连", color = colors.muted, fontSize = 13.sp)
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            WirelessStatusBanner(state, colors, onOpenWirelessSettings)

            // Instant Android 13 post-pair recovery card when mdnsd slept
            if (state.awaitingConnectPort && !state.hasConnect) {
                PostPairRecoveryCard(state.connectPort, state.busy, colors, onConnectPortChange, onOneTapConnect)
            }

            // 6-digit pairing box (auto-submits on 6th digit when pairing dialog is active)
            AutoPairingCard(state, colors, onAutoPairCodeChange, onPairAndConnect)

            // 1-tap reconnect button for returning users (also works when mdnsd slept via remembered port!)
            if (state.hasConnect) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (state.hasPairing) colors.surfaceAlt else colors.accentSoft)
                        .clickable(enabled = !state.busy, onClick = onOneTapConnect)
                        .padding(vertical = 14.dp),
                ) {
                    Text(
                        text = if (state.busy) "正在开启…" else "已配对过？直接开启分身",
                        color = if (state.hasPairing) colors.text else colors.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (state.progress != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(state.progress, color = colors.accent, fontSize = 13.sp)
                }
            }
            state.pairedNotice?.let { Text(it, color = colors.online, fontSize = 13.sp) }
            state.displayError?.let { Text(it, color = colors.danger, fontSize = 13.sp) }

            // Quiet manual fallback
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleAdvanced)
                    .padding(vertical = 4.dp),
            ) {
                Text("无法分屏或手动连接", color = colors.muted, fontSize = 13.sp)
                Spacer(Modifier.width(4.dp))
                ChevronIcon(colors.muted, if (state.showAdvanced) "up" else "down", 11.dp)
            }

            if (state.showAdvanced) {
                WirelessAdvancedFallbackSection(
                    state = state,
                    colors = colors,
                    onStartPairingNotification = onStartPairingNotification,
                    onConnectPortChange = onConnectPortChange,
                    onOneTapConnect = onOneTapConnect,
                    onPairPortChange = onPairPortChange,
                    onPairCodeChange = onPairCodeChange,
                    onManualPair = onManualPair,
                )
            }
        }
    }
}

@Composable
private fun WirelessStatusBanner(
    state: WirelessSetupUiState,
    colors: PocketRunColors,
    onOpenWirelessSettings: () -> Unit,
) {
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
                .background(if (state.wirelessDetected) colors.online else colors.accent),
        )
        Text(
            text = when {
                state.hasPairing -> "已检测到配对窗口"
                state.hasConnect -> "系统「无线调试」已就绪"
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
                .background(if (state.wirelessDetected) colors.surface else colors.accent)
                .clickable(onClick = onOpenWirelessSettings)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Text(
                text = if (state.wirelessDetected) "分屏设置" else "去开启",
                color = if (state.wirelessDetected) colors.accent else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            ChevronIcon(
                color = if (state.wirelessDetected) colors.accent else Color.White,
                direction = "right",
                size = 11.dp,
            )
        }
    }
}

@Composable
private fun PostPairRecoveryCard(
    connectPort: String,
    busy: Boolean,
    colors: PocketRunColors,
    onConnectPortChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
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
                onValueChange = onConnectPortChange,
                placeholder = "5 位连接端口",
                colors = colors,
                bg = colors.surface,
                onDone = onConnect,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                label = if (busy) "连接中…" else "立即连接",
                bg = colors.accent,
                fg = Color.White,
                enabled = !busy,
                onClick = onConnect,
            )
        }
    }
}

@Composable
private fun AutoPairingCard(
    state: WirelessSetupUiState,
    colors: PocketRunColors,
    onAutoPairCodeChange: (String) -> Unit,
    onPairAndConnect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (state.hasPairing) colors.accentSoft else colors.surfaceAlt)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (state.hasPairing) colors.online else colors.muted),
            )
            Text(
                text = if (state.hasPairing) "输入下方弹窗中的 6 位配对码" else "首次开启 · 点「使用配对码」后输入",
                color = colors.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactDigitInput(
                value = state.autoPairCode,
                onValueChange = onAutoPairCodeChange,
                placeholder = "6 位配对码",
                colors = colors,
                bg = colors.surface,
                onDone = onPairAndConnect,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                label = if (state.busy) "连接中…" else "配对并开启",
                bg = if (state.hasPairing) colors.accent else colors.surface,
                fg = if (state.hasPairing) Color.White else colors.accent,
                enabled = !state.busy,
                onClick = onPairAndConnect,
            )
        }
    }
}

@Composable
private fun WirelessAdvancedFallbackSection(
    state: WirelessSetupUiState,
    colors: PocketRunColors,
    onStartPairingNotification: () -> Unit,
    onConnectPortChange: (String) -> Unit,
    onOneTapConnect: () -> Unit,
    onPairPortChange: (String) -> Unit,
    onPairCodeChange: (String) -> Unit,
    onManualPair: () -> Unit,
) {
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
                .clickable(enabled = !state.busy, onClick = onStartPairingNotification)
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
                value = state.connectPort,
                onValueChange = onConnectPortChange,
                placeholder = "连接端口",
                colors = colors,
                bg = colors.surfaceAlt,
                onDone = onOneTapConnect,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                label = "连接",
                bg = colors.accentSoft,
                fg = colors.accent,
                enabled = !state.busy,
                onClick = onOneTapConnect,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactDigitInput(
                value = state.pairPort,
                onValueChange = onPairPortChange,
                placeholder = "配对端口",
                colors = colors,
                bg = colors.surfaceAlt,
                onDone = {},
                modifier = Modifier.weight(1f),
            )
            CompactDigitInput(
                value = state.pairCode,
                onValueChange = onPairCodeChange,
                placeholder = "6 位配对码",
                colors = colors,
                bg = colors.surfaceAlt,
                onDone = onManualPair,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                label = "配对",
                bg = colors.surfaceAlt,
                fg = colors.text,
                enabled = !state.busy,
                onClick = onManualPair,
            )
        }
    }
}
