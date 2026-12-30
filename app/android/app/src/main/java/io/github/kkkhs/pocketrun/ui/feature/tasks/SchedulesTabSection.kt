package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.ui.theme.ClockIcon
import io.github.kkkhs.pocketrun.ui.theme.GlobeIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors

internal fun LazyListScope.schedulesTabSection(
    state: TasksUiState,
    colors: PocketRunColors,
    activity: Activity?,
    onOpenConversation: (String) -> Unit,
    onAction: (TasksAction) -> Unit,
) {
    item(key = "section-mine") {
        Text(
            text = "我的定时助手 (${state.tasks.size})",
            color = colors.muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }

    if (state.tasks.isEmpty()) {
        item(key = "empty-tasks") {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClockIcon(colors.accent, 18.dp)
                    Text("还没有定时任务", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "点击下方模板一键开启，或在聊天里直接说「每天早 8 点帮我搜集 AI 行业新闻」，完成后会自动送到「今日动态」供你阅读。",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    } else {
        items(state.tasks, key = { it.id }) { task ->
            ScheduledTaskCard(
                task = task,
                colors = colors,
                busy = state.isActiveTurn,
                onToggle = { enabled -> onAction(TasksAction.ToggleScheduledTask(task, enabled)) },
                onRunNow = { onAction(TasksAction.RunScheduledTaskNow(task.id, activity)) },
                onOpenResult = onOpenConversation,
                onEdit = { onAction(TasksAction.OpenEditSheet(task)) },
                onDelete = { onAction(TasksAction.RequestDeleteTask(task)) },
            )
        }
    }

    item(key = "section-templates") {
        Spacer(Modifier.height(4.dp))
        Text(
            text = "一键启用常用定时助手",
            color = colors.muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }

    items(BUILTIN_TEMPLATES, key = { it.title }) { template ->
        val alreadyExists = state.tasks.any { it.title == template.title }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .shadow(2.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x10000000))
                .clip(RoundedCornerShape(18.dp))
                .background(colors.cardElevated)
                .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                .padding(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
            ) {
                if (template.kind == ScheduleKind.INTERVAL_HOURS) {
                    GlobeIcon(colors.accent, 18.dp)
                } else {
                    ClockIcon(colors.accent, 18.dp)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(template.title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                Text(template.subtitle, color = colors.muted, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (alreadyExists) colors.surfaceAlt else colors.accentSoft)
                    .clickable(enabled = !alreadyExists) { onAction(TasksAction.ApplyTemplate(template)) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = if (alreadyExists) "已添加" else "一键添加",
                    color = if (alreadyExists) colors.muted else colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    item(key = "hint-footer") {
        Text(
            text = "提示：定时任务通过 Android 原生系统闹钟唤醒并在后台自动运行联网搜索与只读能力，完成后推送通知并汇入「今日动态」。",
            color = colors.muted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
    }
}
