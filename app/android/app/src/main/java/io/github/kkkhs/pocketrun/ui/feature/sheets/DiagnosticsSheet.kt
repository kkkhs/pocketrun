package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.os.Build
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle

@Immutable
internal data class DiagnosticsUiState(
    val androidRelease: String = Build.VERSION.RELEASE,
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val deviceModel: String = Build.MODEL,
    val primaryAbi: String = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
    val appUid: Int = Process.myUid(),
    val adbConnected: Boolean = false,
    val adbUid: Int = -1,
    val backendRunning: Boolean = false,
    val backendPid: Int = -1,
    val backendUid: Int = -1,
    val virtualDisplayReady: Boolean = false,
    val virtualDisplayId: Int? = null,
    val accessibilityReady: Boolean = false,
    val activeEngineWireName: String = DisplayEngineKind.NONE.wireName,
    val linuxReady: Boolean = false,
    val rootfsGeneration: String? = null,
    val preparingLinux: Boolean = false,
    val note: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsSheet(
    state: DiagnosticsUiState,
    onPrepareLinux: () -> Unit,
    onRefreshStatus: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketColors.current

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
                DiagRow("Android 版本", "Android ${state.androidRelease} (API ${state.apiLevel})", colors)
                DiagRow("设备型号 / ABI", "${state.deviceModel} · ${state.primaryAbi}", colors)
                DiagRow("应用 UID", state.appUid.toString(), colors)
                DiagRow("无线 ADB", if (state.adbConnected) "已连接 (UID ${state.adbUid})" else "未连接", colors)
                DiagRow(
                    "Shell 后端",
                    if (state.backendRunning) "运行中 (PID ${state.backendPid}, UID ${state.backendUid})" else "未启动",
                    colors,
                )
                DiagRow(
                    "手机分身虚拟屏",
                    if (state.virtualDisplayReady) "已就绪 (display #${state.virtualDisplayId})" else "未开启",
                    colors,
                )
                DiagRow(
                    "无障碍直控",
                    if (state.accessibilityReady) "已就绪 (当前引擎: ${state.activeEngineWireName})" else "未开启",
                    colors,
                )
                DiagRow(
                    "内置 Linux 沙箱",
                    if (state.linuxReady) "已就绪 (${state.rootfsGeneration})" else "首次使用时自动准备",
                    colors,
                )
            }

            if (state.note != null) Text(state.note, color = colors.accent, fontSize = 12.5.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    label = if (state.preparingLinux) "准备中…" else "预初始化 Linux 沙箱",
                    bg = colors.accentSoft,
                    fg = colors.accent,
                    enabled = !state.preparingLinux,
                    onClick = onPrepareLinux,
                )
                PillButton(
                    label = "刷新状态",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = onRefreshStatus,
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
