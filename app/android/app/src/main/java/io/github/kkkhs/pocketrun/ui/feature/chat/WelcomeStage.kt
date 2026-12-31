package io.github.kkkhs.pocketrun.ui.feature.chat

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.ClockIcon
import io.github.kkkhs.pocketrun.ui.theme.GlobeIcon
import io.github.kkkhs.pocketrun.ui.theme.ImageIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.MemoryDotIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunBrandMark
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.SparkleIcon
import java.util.Calendar

private data class StarterAction(
    val title: String,
    val icon: @Composable () -> Unit,
    val onClick: () -> Unit,
)

@Composable
internal fun WelcomeStage(
    colors: PocketRunColors,
    unreadInboxCount: Int,
    pendingInboxCount: Int,
    enabledScheduledCount: Int,
    onOpenInbox: () -> Unit,
    onPickImage: () -> Unit,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..10 -> "早上好，今天想处理什么？"
            in 11..13 -> "中午好，有什么需要帮忙？"
            in 14..17 -> "下午好，今天想处理什么？"
            else -> "晚上好，随时为你待命"
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        PocketRunBrandMark(size = 68.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            text = greeting,
            color = colors.text,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "能识图、会联网、懂你习惯的随身 AI 助手",
            color = colors.muted,
            fontSize = 13.5.sp,
        )

        Spacer(Modifier.height(14.dp))
        if (pendingInboxCount > 0 || enabledScheduledCount > 0) {
            val summaryText = when {
                unreadInboxCount > 0 -> "今日有 $unreadInboxCount 条新简报 / 动态待阅读"
                pendingInboxCount > 0 -> "今日动态中心有 $pendingInboxCount 项待处理"
                else -> "$enabledScheduledCount 个定时助手运行中 · 今日动态中心"
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenInbox)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                InboxIcon(colors.accent, 16.dp)
                Text(
                    text = summaryText,
                    color = colors.accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("查看 ›", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                    .clickable {
                        onPickPrompt("帮我建一个每天早 8:30 的定时任务，自动联网搜集今天最值得关注的 3 条 AI 与生活科技早报")
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                ClockIcon(colors.accent, 15.dp)
                Text(
                    text = "每天早 8:30 自动为你推送专属早报",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("开启 ›", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(16.dp))

        val starters = listOf(
            StarterAction(
                title = "发张照片或截图，提取重点或翻译",
                icon = { ImageIcon(colors.accent, 16.dp) },
                onClick = onPickImage,
            ),
            StarterAction(
                title = "搜一下今天最热的 AI 与科技动态",
                icon = { GlobeIcon(colors.accent, 16.dp) },
                onClick = { onPickPrompt("搜一下今天最值得关注的 AI 与科技热点，整理 3 条简报并附来源") },
            ),
            StarterAction(
                title = "帮我规划今天的高效待办清单",
                icon = { SparkleIcon(colors.accent, 16.dp) },
                onClick = { onPickPrompt("帮我规划今天的高效待办清单，先问我 2 个简短问题了解情况") },
            ),
            StarterAction(
                title = "记住习惯：回复简短分点，先给结论",
                icon = { MemoryDotIcon(colors.accent, 15.dp) },
                onClick = { onPickPrompt("请记住我的偏好：以后回复尽量简短分点，优先给结论，少说废话。") },
            ),
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            starters.forEach { starter ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (colors.dark) 2.dp else 5.dp,
                            shape = RoundedCornerShape(20.dp),
                            ambientColor = Color(0x14000000),
                            spotColor = Color(0x10000000),
                        )
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.cardElevated)
                        .border(0.8.dp, colors.hairline, RoundedCornerShape(20.dp))
                        .clickable(onClick = starter.onClick)
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.accentSoft),
                    ) {
                        starter.icon()
                    }
                    Text(
                        text = starter.title,
                        color = colors.text,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
            }
        }
    }
}
