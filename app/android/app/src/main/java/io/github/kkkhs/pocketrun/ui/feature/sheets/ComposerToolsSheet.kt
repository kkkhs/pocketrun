package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.ui.theme.CameraIcon
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.FolderIcon
import io.github.kkkhs.pocketrun.ui.theme.GridAppsIcon
import io.github.kkkhs.pocketrun.ui.theme.ImageIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.MemoryDotIcon
import io.github.kkkhs.pocketrun.ui.theme.PhoneScreenIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle

@Immutable
internal data class ComposerToolsUiState(
    val includeMemory: Boolean = true,
    val workspaceFileCount: Int = 0,
    val memoryNoteCount: Int = 0,
    val approvalMode: ChatApprovalMode = ChatApprovalMode.ASK_SENSITIVE,
    val enabledScheduledCount: Int = 0,
    val unreadInboxCount: Int = 0,
    val pendingInboxCount: Int = 0,
    val accessibilityConnected: Boolean = false,
    val liveScreenActive: Boolean = false,
    val liveScreenStageLabel: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerToolsSheet(
    state: ComposerToolsUiState,
    onToggleMemory: (Boolean) -> Unit,
    onSelectApprovalMode: (ChatApprovalMode) -> Unit,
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
                            state.liveScreenActive -> "运行中 · ${state.liveScreenStageLabel}"
                            state.accessibilityConnected -> "无障碍已就绪 · 边聊边看当前屏自动操作"
                            else -> "免无线调试 · 悬浮字幕窗 + 蓝色操作指针"
                        },
                        color = if (state.liveScreenActive || state.accessibilityConnected) colors.accent else colors.textSecondary,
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
                        state.unreadInboxCount > 0 -> "${state.unreadInboxCount} 条未读 · ${state.enabledScheduledCount} 个定时"
                        state.pendingInboxCount > 0 -> "${state.pendingInboxCount} 项待处理 · ${state.enabledScheduledCount} 个定时"
                        state.enabledScheduledCount > 0 -> "${state.enabledScheduledCount} 个定时助手运行中"
                        else -> "简报收件箱与定时任务"
                    },
                    icon = {
                        InboxIcon(
                            if (state.pendingInboxCount > 0 || state.enabledScheduledCount > 0) colors.online else colors.accent,
                            18.dp,
                        )
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onDismiss()
                        onOpenTasks()
                    },
                )
                ToolActionTile(
                    title = "我的文件",
                    subtitle = "${state.workspaceFileCount} 个私有文件",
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
                    subtitle = if (state.memoryNoteCount == 0) "点击添加偏好" else "已存 ${state.memoryNoteCount} 条",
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
                    .clickable { onToggleMemory(!state.includeMemory) }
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
                        .background(if (state.includeMemory) colors.accent else colors.border)
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (state.includeMemory) "已开启" else "未开启",
                        color = if (state.includeMemory) Color.White else colors.textSecondary,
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
                        "默认确认" to ChatApprovalMode.ASK_SENSITIVE,
                        "日常免批" to ChatApprovalMode.AUTO_SAFE,
                        "全自动" to ChatApprovalMode.TURBO,
                    ).forEach { (label, mode) ->
                        val selected = state.approvalMode == mode
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) colors.surface else Color.Transparent)
                                .clickable { onSelectApprovalMode(mode) }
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
