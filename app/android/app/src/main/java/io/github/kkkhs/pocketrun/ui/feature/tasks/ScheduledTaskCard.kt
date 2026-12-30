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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskClock
import io.github.kkkhs.pocketrun.ui.theme.EditIcon
import io.github.kkkhs.pocketrun.ui.theme.PlayIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon

@Composable
internal fun ScheduledTaskCard(
    task: ScheduledTask,
    colors: PocketRunColors,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onOpenResult: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheduleText = remember(task) { ScheduledTaskClock.formatScheduleLabel(task) }
    val nextRunText = remember(task) { ScheduledTaskClock.formatNextRunLabel(task) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(3.dp, RoundedCornerShape(20.dp), ambientColor = Color(0x12000000))
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardElevated)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(15.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = task.title,
                    color = colors.text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = scheduleText,
                        color = if (task.enabled) colors.accent else colors.muted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (task.enabled) colors.accentSoft else colors.surfaceAlt)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    Text(
                        text = "下次：$nextRunText",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
            }
            Switch(
                checked = task.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.accent,
                    uncheckedThumbColor = colors.surface,
                    uncheckedTrackColor = colors.border,
                ),
            )
        }

        Text(
            text = task.prompt,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (task.lastSummary.isNotBlank()) {
            val statusColor = when (task.lastStatus) {
                "succeeded" -> colors.online
                "running" -> colors.accent
                "failed" -> colors.danger
                else -> colors.muted
            }
            val statusText = when (task.lastStatus) {
                "succeeded" -> "上次已完成"
                "running" -> "正在执行…"
                "failed" -> "上次未完成"
                else -> "待运行"
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .clickable(enabled = !task.lastConversationId.isNullOrBlank()) {
                        task.lastConversationId?.let(onOpenResult)
                    }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(statusText, color = statusColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    if (!task.lastConversationId.isNullOrBlank()) {
                        Text("查看简报 ›", color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text(
                    text = task.lastSummary,
                    color = colors.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (busy) colors.surfaceAlt else colors.accentSoft)
                    .clickable(enabled = !busy, onClick = onRunNow)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                PlayIcon(if (busy) colors.muted else colors.accent, 12.dp)
                Text(
                    text = if (task.lastStatus == "running") "执行中…" else "立即运行",
                    color = if (busy) colors.muted else colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (!task.lastConversationId.isNullOrBlank()) {
                Text(
                    text = "最近结果",
                    color = colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .clickable { onOpenResult(task.lastConversationId) }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .semantics { contentDescription = "编辑定时任务" }
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onEdit),
            ) {
                EditIcon(colors.muted, 14.dp)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .semantics { contentDescription = "删除定时任务" }
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onDelete),
            ) {
                TrashIcon(colors.muted, 14.dp)
            }
        }
    }
}
