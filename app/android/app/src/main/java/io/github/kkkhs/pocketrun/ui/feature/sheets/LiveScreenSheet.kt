package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PhoneScreenIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveScreenSheet(
    viewModelFactory: ViewModelProvider.Factory,
    onDismiss: () -> Unit,
    onOpenWireless: () -> Unit,
) {
    val viewModel: LiveScreenViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onAction(LiveScreenAction.UpdateMicPermission(granted = granted, userDeclined = !granted))
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onAction(LiveScreenAction.UpdateMicPermission(granted = granted, userDeclined = false))
    }

    LaunchedEffect(state.accessibilityConnected) {
        viewModel.onAction(LiveScreenAction.RefreshReadiness)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                LiveScreenEffect.Dismiss -> onDismiss()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (state.liveActive || state.accessibilityConnected) colors.accentSoft else colors.surfaceAlt),
                ) {
                    PhoneScreenIcon(
                        if (state.liveActive || state.accessibilityConnected) colors.accent else colors.textSecondary,
                        19.dp,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("实时语音看屏控机", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = when {
                            state.liveActive -> "运行中 · ${state.liveStageLabel}"
                            state.accessibilityConnected -> "无障碍手势已就绪 · 随时悬浮看屏操作"
                            else -> "免开发者选项与无线调试，一步开启直控当前屏"
                        },
                        color = if (state.liveActive || state.accessibilityConnected) colors.online else colors.muted,
                        fontSize = 12.5.sp,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.onAction(LiveScreenAction.OpenAccessibilitySettings) }
                        .padding(vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.accessibilityConnected) colors.online else colors.danger),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("无障碍屏幕与手势服务", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (state.accessibilityConnected) {
                                "已开启 · 支持看当前屏、悬浮字幕与操作指针"
                            } else {
                                "在系统「无障碍」里找到 PocketRun 并打开开关"
                            },
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (state.accessibilityConnected) "已就绪" else "去开启 ›",
                        color = if (state.accessibilityConnected) colors.online else colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp, modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.micGranted) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        .padding(vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.micGranted) colors.online else colors.muted),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("麦克风连续语音（可选）", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (state.micGranted) {
                                "已授权 · 支持语音直说与说话打断"
                            } else {
                                "不授权也可在悬浮窗里点「看当前屏」或「打字」"
                            },
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (state.micGranted) "已授权" else "授权",
                        color = if (state.micGranted) colors.online else colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceAlt)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                LiveToggleRow(
                    title = "可视化操作指针",
                    subtitle = "AI 点击和滑动屏幕时显示蓝色光圈与轨迹",
                    checked = state.showCursorOverlay,
                    colors = colors,
                    onCheckedChange = { viewModel.onAction(LiveScreenAction.SetShowCursorOverlay(it)) },
                )
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                LiveToggleRow(
                    title = "悬浮字幕与控制窗",
                    subtitle = "零权限浮在应用上方，支持收起、审批与一键停止",
                    checked = state.showCaptionOverlay,
                    colors = colors,
                    onCheckedChange = { viewModel.onAction(LiveScreenAction.SetShowCaptionOverlay(it)) },
                )
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                LiveToggleRow(
                    title = "控屏语音自动播报",
                    subtitle = "操作或看屏完成后自动用自然中文朗读结果",
                    checked = state.liveVoicePlayback,
                    colors = colors,
                    onCheckedChange = { viewModel.onAction(LiveScreenAction.SetLiveVoicePlayback(it)) },
                )
            }

            state.hint?.let { hintText ->
                Text(hintText, color = colors.danger, fontSize = 12.5.sp)
            }

            if (state.liveActive) {
                PillButton(
                    label = "停止实时看屏",
                    bg = colors.danger,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { viewModel.onAction(LiveScreenAction.StopSession) },
                )
            } else if (!state.accessibilityConnected) {
                PillButton(
                    label = "前往系统设置开启「PocketRun 手势」›",
                    bg = colors.accent,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { viewModel.onAction(LiveScreenAction.OpenAccessibilitySettings) },
                )
            } else {
                PillButton(
                    label = "开始实时看屏（自动悬浮到桌面）",
                    bg = colors.accent,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { viewModel.onAction(LiveScreenAction.StartSession) },
                )
            }

            Row(
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onDismiss()
                        onOpenWireless()
                    }
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    text = "想在后台不打扰主屏？切换无线 ADB 手机分身 ›",
                    color = colors.muted,
                    fontSize = 12.5.sp,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun LiveToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    colors: PocketRunColors,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.muted, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.accent,
            ),
        )
    }
}
