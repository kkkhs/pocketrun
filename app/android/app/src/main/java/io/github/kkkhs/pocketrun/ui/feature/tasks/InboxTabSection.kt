package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskClock
import io.github.kkkhs.pocketrun.ui.theme.ClockIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.PillButton

internal fun LazyListScope.inboxTabSection(
    state: TasksUiState,
    colors: PocketRunColors,
    activity: Activity?,
    onAction: (TasksAction) -> Unit,
) {
    // Today's KPI overview strip
    item(key = "inbox-metrics") {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            MetricMiniCard("待处理", state.pendingCount.toString(), state.pendingCount > 0, colors, Modifier.weight(1f))
            MetricMiniCard("今日产出", state.todayCount.toString(), false, colors, Modifier.weight(1f))
            MetricMiniCard("定时助手", state.enabledTaskCount.toString(), false, colors, Modifier.weight(1f))
        }
    }

    // Filter bar + Mark all read / Clear done
    item(key = "inbox-filter") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            InboxFilter.entries.forEach { filter ->
                val selected = state.inboxFilter == filter
                Text(
                    text = filter.label,
                    color = if (selected) colors.accent else colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                        .clickable { onAction(TasksAction.SelectInboxFilter(filter)) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (state.unreadCount > 0) {
                Text(
                    text = "全部已读",
                    color = colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .clickable { onAction(TasksAction.MarkAllInboxRead) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            } else if (state.doneCount > 0 && state.inboxFilter != InboxFilter.PENDING) {
                Text(
                    text = "清理已处理",
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .clickable { onAction(TasksAction.ClearDoneInbox) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }
    }

    // Upcoming next scheduled run preview strip
    val nextTask = state.nextTask
    if (nextTask != null) {
        item(key = "next-schedule-preview") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(horizontal = 13.dp, vertical = 11.dp),
            ) {
                ClockIcon(colors.accent, 16.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "下一场定时：${nextTask.title}",
                        color = colors.text,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${ScheduledTaskClock.formatScheduleLabel(nextTask)} · 下次 ${ScheduledTaskClock.formatNextRunLabel(nextTask)}",
                        color = colors.muted,
                        fontSize = 11.5.sp,
                    )
                }
                Text(
                    text = "立即运行",
                    color = if (state.isActiveTurn) colors.muted else colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.surface)
                        .clickable(enabled = !state.isActiveTurn) {
                            onAction(TasksAction.RunScheduledTaskNow(nextTask.id, activity))
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }

    // Inbox Feed Items or Clean Catch-up Empty State
    if (state.filteredInbox.isEmpty()) {
        item(key = "inbox-empty") {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InboxIcon(colors.accent, 18.dp)
                    Text(
                        text = if (state.inboxFilter == InboxFilter.PENDING) "当前待办与简报已全部处理完" else "暂无动态记录",
                        color = colors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "之后每一次定时早报推送、联网调研总结或生成的文件笔记，都会自动汇总到这里供你集中阅读、标记已处理与回溯。",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        label = "去配置定时助手",
                        bg = colors.accentSoft,
                        fg = colors.accent,
                        onClick = { onAction(TasksAction.SelectTab(MissionTab.SCHEDULES)) },
                    )
                }
            }
        }
    } else {
        items(state.filteredInbox, key = { it.id }) { item ->
            InboxFeedCard(
                item = item,
                colors = colors,
                isSpeaking = state.speakingItemId == item.id,
                onToggleSpeak = { onAction(TasksAction.ToggleSpeakInboxItem(item)) },
                onOpen = { onAction(TasksAction.OpenInboxItem(item)) },
                onToggleDone = { onAction(TasksAction.ToggleInboxDone(item)) },
                onDelete = { onAction(TasksAction.DeleteInboxItem(item.id)) },
            )
        }
    }
}

@Composable
private fun MetricMiniCard(
    label: String,
    value: String,
    highlight: Boolean,
    colors: PocketRunColors,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(if (highlight) colors.accentSoft else colors.surfaceAlt)
            .border(1.dp, if (highlight) colors.accent.copy(alpha = 0.22f) else colors.border, RoundedCornerShape(15.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
    ) {
        Text(
            text = value,
            color = if (highlight) colors.accent else colors.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            color = if (highlight) colors.accent else colors.muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
