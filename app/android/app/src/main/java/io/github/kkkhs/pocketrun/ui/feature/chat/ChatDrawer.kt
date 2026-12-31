package io.github.kkkhs.pocketrun.ui.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatConversation
import io.github.kkkhs.pocketrun.ui.theme.CloseIcon
import io.github.kkkhs.pocketrun.ui.theme.FolderIcon
import io.github.kkkhs.pocketrun.ui.theme.GridAppsIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.NewChatIcon
import io.github.kkkhs.pocketrun.ui.theme.PhoneScreenIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunBrandMark
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.SearchIcon
import io.github.kkkhs.pocketrun.ui.theme.SettingsGearIcon
import io.github.kkkhs.pocketrun.ui.theme.ShieldIcon
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon

@Composable
internal fun ChatDrawerSheet(
    state: ChatUiState,
    colors: PocketRunColors,
    onNewConversation: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onRequestDeleteConversation: (ChatConversation) -> Unit,
    onOpenTasks: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onLaunchQuickPopup: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    ModalDrawerSheet(
        drawerContainerColor = colors.surface,
        modifier = Modifier.width(304.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                PocketRunBrandMark(size = 34.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text("PocketRun", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("你的随身 AI 助手", color = colors.muted, fontSize = 11.5.sp)
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accentSoft)
                    .clickable(onClick = onNewConversation)
                    .padding(vertical = 11.dp),
            ) {
                NewChatIcon(colors.accent, 15.dp)
                Spacer(Modifier.width(8.dp))
                Text("新建对话", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
            ) {
                SearchIcon(colors.muted, 14.dp)
                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.weight(1f)) {
                    if (state.drawerQuery.isEmpty()) {
                        Text("搜索历史对话与简报…", color = colors.muted, fontSize = 13.sp)
                    }
                    BasicTextField(
                        value = state.drawerQuery,
                        onValueChange = onQueryChanged,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_drawer_search"),
                    )
                }
                if (state.drawerQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClearQuery)
                            .padding(2.dp),
                    ) {
                        CloseIcon(colors.muted, 11.dp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = if (state.drawerQuery.isBlank()) {
                    "历史对话 (${state.conversations.size})"
                } else {
                    "匹配结果 (${state.filteredConversations.size})"
                },
                color = colors.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (state.filteredConversations.isEmpty()) {
                    Text(
                        text = if (state.drawerQuery.isBlank()) {
                            "暂无历史会话"
                        } else {
                            "未找到包含「${state.drawerQuery.trim()}」的对话"
                        },
                        color = colors.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    )
                } else {
                    state.filteredConversations.forEach { conv ->
                        val selected = state.activeConversation?.id == conv.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) colors.surfaceAlt else Color.Transparent)
                                .clickable { onSelectConversation(conv.id) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = conv.title.ifBlank { "新对话" },
                                color = if (selected) colors.accent else colors.text,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onRequestDeleteConversation(conv) }
                                    .padding(4.dp),
                            ) {
                                TrashIcon(colors.muted, 13.dp)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.hairline, thickness = 0.8.dp)
            Spacer(Modifier.height(8.dp))
            DrawerMenuItem(
                label = when {
                    state.unreadInboxCount > 0 -> "今日动态与任务 (${state.unreadInboxCount} 未读)"
                    state.pendingInboxCount > 0 -> "今日动态与任务 (${state.pendingInboxCount} 待处理)"
                    state.enabledScheduledCount > 0 -> "今日动态与任务 (${state.enabledScheduledCount} 定时)"
                    else -> "今日动态与任务中心"
                },
                icon = {
                    InboxIcon(
                        if (state.unreadInboxCount > 0 || state.enabledScheduledCount > 0) {
                            colors.accent
                        } else {
                            colors.textSecondary
                        },
                        16.dp,
                    )
                },
                colors = colors,
                onClick = onOpenTasks,
            )
            DrawerMenuItem(
                label = "我的文件 (${state.workspaceFileCount})",
                icon = { FolderIcon(colors.textSecondary, 16.dp) },
                colors = colors,
                onClick = onOpenFiles,
            )
            DrawerMenuItem(
                label = when {
                    state.liveScreenActive -> "实时看屏控机（运行中）"
                    state.accessibilityConnected -> "实时看屏控机（已就绪）"
                    else -> "实时看屏控机（免配对）"
                },
                icon = {
                    PhoneScreenIcon(
                        if (state.liveScreenActive || state.accessibilityConnected) colors.accent else colors.textSecondary,
                        16.dp,
                    )
                },
                colors = colors,
                onClick = onOpenLiveScreen,
            )
            DrawerMenuItem(
                label = "设置与模型",
                icon = { SettingsGearIcon(colors.textSecondary, 16.dp) },
                colors = colors,
                onClick = onOpenSettings,
            )
            DrawerMenuItem(
                label = "悬浮快捷窗（随时唤醒）",
                icon = { GridAppsIcon(colors.textSecondary, 16.dp) },
                colors = colors,
                onClick = onLaunchQuickPopup,
            )
            if (state.developerMode) {
                DrawerMenuItem(
                    label = "原生内核诊断",
                    icon = { ShieldIcon(colors.textSecondary, 16.dp) },
                    colors = colors,
                    onClick = onOpenDiagnostics,
                )
            }
        }
    }
}

@Composable
private fun DrawerMenuItem(
    label: String,
    icon: @Composable () -> Unit,
    colors: PocketRunColors,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
    ) {
        icon()
        Text(label, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
    }
}
