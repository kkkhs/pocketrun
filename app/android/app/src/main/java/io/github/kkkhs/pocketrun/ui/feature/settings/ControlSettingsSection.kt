package io.github.kkkhs.pocketrun.ui.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.ui.theme.CheckIcon
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors

@Composable
internal fun ControlSettingsSection(
    state: SettingsUiState,
    colors: PocketRunColors,
    onOpenLiveScreen: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onAction: (SettingsAction) -> Unit,
) {
    SettingsGroupCard(title = "工具执行审批策略", colors = colors) {
        val modes = listOf(
            Triple(ChatApprovalMode.ASK_SENSITIVE, "默认（每次确认）", "写入文件、跑命令、操作应用前逐次弹出审批"),
            Triple(ChatApprovalMode.AUTO_SAFE, "智能（日常免批 · 推荐）", "联网检索、读文件与记忆自动放行，修改、定时与操作应用仍需确认"),
            Triple(ChatApprovalMode.TURBO, "全自动（连续执行）", "适合信任任务，自动放行工具调用并支持随时暂停"),
        )
        modes.forEachIndexed { idx, (mode, title, desc) ->
            if (idx > 0) HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAction(SettingsAction.SelectApprovalMode(mode)) }
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    Text(desc, color = colors.muted, fontSize = 12.sp)
                }
                if (state.approvalMode == mode) {
                    CheckIcon(colors.accent, 16.dp)
                }
            }
        }
    }

    SettingsGroupCard(title = "外观主题", colors = colors) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceAlt)
                .padding(3.dp),
        ) {
            ThemePreference.entries.forEach { pref ->
                val selected = state.themePreference == pref
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) colors.surface else Color.Transparent)
                        .clickable { onAction(SettingsAction.SelectThemePreference(pref)) }
                        .padding(vertical = 8.dp),
                ) {
                    Text(
                        text = pref.label,
                        color = if (selected) colors.text else colors.muted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }

    SettingsGroupCard(title = "实时看屏与手机操控", colors = colors) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenLiveScreen)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("实时语音看屏控机（免无线调试）", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = when {
                        state.liveScreenActive -> "运行中 · ${state.liveScreenStageLabel}"
                        state.accessibilityConnected -> "无障碍手势已开启 · 点击立即启动悬浮看屏"
                        else -> "开启系统无障碍即可看当前屏并配合操作指针执行"
                    },
                    color = if (state.liveScreenActive || state.accessibilityConnected) colors.online else colors.muted,
                    fontSize = 12.sp,
                )
            }
            ChevronIcon(colors.muted, "right", 13.dp)
        }
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        Column(modifier = Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("手机操作方式", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp),
            ) {
                AppControlMode.entries.forEach { mode ->
                    val selected = state.appControlMode == mode
                    val shortLabel = when (mode) {
                        AppControlMode.AUTO -> "智能优先"
                        AppControlMode.ACCESSIBILITY -> "无障碍直控"
                        AppControlMode.VIRTUAL_DISPLAY -> "后台分身"
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.surface else Color.Transparent)
                            .clickable { onAction(SettingsAction.SelectAppControlMode(mode)) }
                            .padding(vertical = 7.dp),
                    ) {
                        Text(
                            text = shortLabel,
                            color = if (selected) colors.text else colors.muted,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            Text(state.appControlMode.description, color = colors.muted, fontSize = 12.sp)
        }
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        SettingsSwitchRow(
            title = "操作指针动效",
            subtitle = "点击与滑动时在屏幕显示蓝色光圈和轨迹",
            checked = state.showCursorOverlay,
            colors = colors,
            onCheckedChange = { onAction(SettingsAction.SetShowCursorOverlay(it)) },
        )
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        SettingsSwitchRow(
            title = "悬浮字幕控制窗",
            subtitle = "零额外权限浮在应用上方，支持收起与一键停止",
            checked = state.showCaptionOverlay,
            colors = colors,
            onCheckedChange = { onAction(SettingsAction.SetShowCaptionOverlay(it)) },
        )
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        SettingsSwitchRow(
            title = "控屏语音播报",
            subtitle = "实时看屏回答完后自动用语音念出结论",
            checked = state.liveVoicePlayback,
            colors = colors,
            onCheckedChange = { onAction(SettingsAction.SetLiveVoicePlayback(it)) },
        )
    }

    SettingsGroupCard(title = "本机能力与高级选项", colors = colors) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenWireless)
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("手机分身（后台无线 ADB 虚拟屏）", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = if (state.virtualDisplayReady) {
                        "已就绪 · 可后台操控第三方应用不打扰主屏"
                    } else {
                        "进阶选项：让 AI 在后台独立虚拟屏操作其他 App"
                    },
                    color = if (state.virtualDisplayReady) colors.online else colors.muted,
                    fontSize = 12.sp,
                )
            }
            ChevronIcon(colors.muted, "right", 13.dp)
        }
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        SettingsSwitchRow(
            title = "开发者模式",
            subtitle = "显示模型原始标识、协议细节与原生内核诊断入口",
            checked = state.developerMode,
            colors = colors,
            titleFontSizeSp = 14.5f,
            onCheckedChange = { onAction(SettingsAction.SetDeveloperMode(it)) },
        )
        if (state.developerMode) {
            HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenDiagnostics)
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("原生内核状态与 Linux 沙箱", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    Text("查看 UID / 无线 ADB / PRoot Rootfs 诊断状态", color = colors.muted, fontSize = 12.sp)
                }
                ChevronIcon(colors.muted, "right", 13.dp)
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    colors: PocketRunColors,
    titleFontSizeSp: Float = 14f,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = titleFontSizeSp.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.muted, fontSize = 12.sp)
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
