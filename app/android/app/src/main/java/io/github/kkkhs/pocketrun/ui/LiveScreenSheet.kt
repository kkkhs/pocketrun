package io.github.kkkhs.pocketrun.ui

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.ui.components.PillButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveScreenSheet(
    runtime: PocketRunRuntime,
    onDismiss: () -> Unit,
    onOpenWireless: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val a11y by runtime.agent.accessibilityState.collectAsState()
    val liveState by runtime.liveScreen.state.collectAsState()
    val modelConfig by runtime.agent.modelConfig.collectAsState()
    val showCursor by runtime.agent.showCursorOverlay.collectAsState()
    val showCaption by runtime.agent.showCaptionOverlay.collectAsState()
    val liveTts by runtime.agent.liveVoicePlayback.collectAsState()

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hint by remember { mutableStateOf<String?>(null) }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (!granted) hint = "未授予麦克风权限也没关系，悬浮窗里仍可点「看当前屏」或「打字」控机。"
    }

    LaunchedEffect(a11y.connected) {
        runtime.agent.refreshReadiness()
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
                        .background(if (liveState.active || a11y.connected) colors.accentSoft else colors.surfaceAlt),
                ) {
                    PhoneScreenIcon(if (liveState.active || a11y.connected) colors.accent else colors.textSecondary, 19.dp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("实时语音看屏控机", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = when {
                            liveState.active -> "运行中 · ${liveState.stageLabel}"
                            a11y.connected -> "无障碍手势已就绪 · 随时悬浮看屏操作"
                            else -> "免开发者选项与无线调试，一步开启直控当前屏"
                        },
                        color = if (liveState.active || a11y.connected) colors.online else colors.muted,
                        fontSize = 12.5.sp,
                    )
                }
            }

            // Readiness status card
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
                        .clickable { runtime.agent.openAccessibilitySettings() }
                        .padding(vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (a11y.connected) colors.online else colors.danger),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("无障碍屏幕与手势服务", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (a11y.connected) "已开启 · 支持看当前屏、悬浮字幕与操作指针" else "在系统「无障碍」里找到 PocketRun 并打开开关",
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (a11y.connected) "已就绪" else "去开启 ›",
                        color = if (a11y.connected) colors.online else colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp, modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !micGranted) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        .padding(vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (micGranted) colors.online else colors.muted),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("麦克风连续语音（可选）", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (micGranted) "已授权 · 支持语音直说与说话打断" else "不授权也可在悬浮窗里点「看当前屏」或「打字」",
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (micGranted) "已授权" else "授权",
                        color = if (micGranted) colors.online else colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Experience toggles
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
                    checked = showCursor,
                    colors = colors,
                    onCheckedChange = { runtime.agent.setShowCursorOverlay(it) },
                )
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                LiveToggleRow(
                    title = "悬浮字幕与控制窗",
                    subtitle = "零权限浮在应用上方，支持收起、审批与一键停止",
                    checked = showCaption,
                    colors = colors,
                    onCheckedChange = { runtime.agent.setShowCaptionOverlay(it) },
                )
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                LiveToggleRow(
                    title = "控屏语音自动播报",
                    subtitle = "操作或看屏完成后自动用自然中文朗读结果",
                    checked = liveTts,
                    colors = colors,
                    onCheckedChange = { runtime.agent.setLiveVoicePlayback(it) },
                )
            }

            if (hint != null) {
                Text(hint!!, color = colors.danger, fontSize = 12.5.sp)
            }

            // Primary CTA
            if (liveState.active) {
                PillButton(
                    label = "停止实时看屏",
                    bg = colors.danger,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        runtime.liveScreen.stopSession("已手动停止实时看屏")
                        onDismiss()
                    },
                )
            } else if (!a11y.connected) {
                PillButton(
                    label = "前往系统设置开启「PocketRun 手势」›",
                    bg = colors.accent,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { runtime.agent.openAccessibilitySettings() },
                )
            } else {
                PillButton(
                    label = "开始实时看屏（自动悬浮到桌面）",
                    bg = colors.accent,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!modelConfig.hasCredential) {
                            hint = "请先在「设置与模型」中配置并保存模型 API Key。"
                            return@PillButton
                        }
                        if (runtime.liveScreen.startSession(minimizeToHome = true)) {
                            onDismiss()
                        } else {
                            hint = "未能连接无障碍服务，请重新开关一次「PocketRun 屏幕与手势助手」。"
                        }
                    },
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
