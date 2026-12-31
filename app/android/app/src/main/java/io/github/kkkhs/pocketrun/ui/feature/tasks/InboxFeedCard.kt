package io.github.kkkhs.pocketrun.ui.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.ui.theme.CheckIcon
import io.github.kkkhs.pocketrun.ui.theme.ClockIcon
import io.github.kkkhs.pocketrun.ui.theme.FolderIcon
import io.github.kkkhs.pocketrun.ui.theme.GlobeIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.ShieldIcon
import io.github.kkkhs.pocketrun.ui.theme.SparkleIcon
import io.github.kkkhs.pocketrun.ui.theme.SpeakerIcon
import io.github.kkkhs.pocketrun.ui.theme.StopSquareIcon
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon

@Composable
internal fun InboxFeedCard(
    item: AgentInboxItem,
    colors: PocketRunColors,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onOpen: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val isUnread = item.status == InboxItemStatus.UNREAD
    val isDone = item.status == InboxItemStatus.DONE
    val timeLabel = remember(item.createdAtMillis) { AgentInboxCodec.formatRelativeTime(item.createdAtMillis) }
    val isManualPin = item.kind == InboxItemKind.BRIEFING && item.taskId.isNullOrBlank()
    val kindLabel = when {
        isManualPin -> "收藏动态"
        item.kind == InboxItemKind.BRIEFING -> "定时简报"
        item.kind == InboxItemKind.RESEARCH -> if (item.sourceCount > 0) "联网调研 · ${item.sourceCount} 次检索" else "联网调研"
        item.kind == InboxItemKind.ARTIFACT -> "文件产出"
        else -> "执行提醒"
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (isDone) 1.dp else 3.dp, RoundedCornerShape(20.dp), ambientColor = Color(0x12000000))
            .clip(RoundedCornerShape(20.dp))
            .background(if (isDone) colors.surfaceAlt else colors.cardElevated)
            .border(
                width = 1.dp,
                color = if (isUnread) colors.accent.copy(alpha = 0.35f) else colors.border,
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(enabled = !item.conversationId.isNullOrBlank(), onClick = onOpen)
            .padding(15.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (item.kind == InboxItemKind.ALERT) colors.dangerSoft else colors.accentSoft),
            ) {
                when {
                    isManualPin -> SparkleIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.BRIEFING -> ClockIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.RESEARCH -> GlobeIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.ARTIFACT -> FolderIcon(colors.accent, 15.dp)
                    else -> ShieldIcon(colors.danger, 15.dp)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isUnread) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.accent))
                    }
                    Text(
                        text = item.title,
                        color = if (isDone) colors.muted else colors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = "$kindLabel · $timeLabel",
                    color = colors.muted,
                    fontSize = 11.5.sp,
                )
            }
        }

        if (item.summary.isNotBlank()) {
            Text(
                text = item.summary,
                color = if (isDone) colors.muted else colors.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (!item.conversationId.isNullOrBlank()) {
                Text(
                    text = "阅读完整内容",
                    color = colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.accentSoft)
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isSpeaking) colors.accentSoft else colors.surfaceAlt)
                    .clickable(onClick = onToggleSpeak)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                if (isSpeaking) {
                    StopSquareIcon(colors.accent, 11.dp)
                    Text("停止", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    SpeakerIcon(colors.textSecondary, 12.dp)
                    Text("听一听", color = colors.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onToggleDone)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                CheckIcon(if (isDone) colors.online else colors.textSecondary, 12.dp)
                Text(
                    text = if (isDone) "已处理" else "完成",
                    color = if (isDone) colors.online else colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onDelete),
            ) {
                TrashIcon(colors.muted, 13.dp)
            }
        }
    }
}
