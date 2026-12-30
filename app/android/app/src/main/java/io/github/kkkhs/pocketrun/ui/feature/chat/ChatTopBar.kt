package io.github.kkkhs.pocketrun.ui.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.MenuIcon
import io.github.kkkhs.pocketrun.ui.theme.NewChatIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors

/**
 * Mainstream 3-anchor top bar (Left: Drawer with unread badge, Center: Model selector pill, Right: New Chat).
 */
@Composable
internal fun ChatTopBar(
    activeProfileLabel: String,
    unreadInboxCount: Int,
    colors: PocketRunColors,
    onOpenDrawer: () -> Unit,
    onOpenModelSwitcher: () -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(modifier = Modifier.align(Alignment.CenterStart)) {
            TopCircleButton(
                contentDescription = "打开侧边栏",
                onClick = onOpenDrawer,
            ) {
                MenuIcon(colors.text, 17.dp)
            }
            if (unreadInboxCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 220.dp)
                .clip(RoundedCornerShape(99.dp))
                .clickable(onClick = onOpenModelSwitcher)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = activeProfileLabel,
                color = colors.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ChevronIcon(colors.muted, "down", 13.dp)
        }

        TopCircleButton(
            contentDescription = "新建对话",
            onClick = onNewChat,
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            NewChatIcon(colors.text, 16.dp)
        }
    }
}

@Composable
internal fun OtherConversationActiveBanner(
    phase: ChatPhase,
    colors: PocketRunColors,
    onReturnToActive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .clickable(onClick = onReturnToActive)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(colors.accent),
        )
        Text(
            text = if (phase == ChatPhase.WAITING_APPROVAL) {
                "另一段对话正在等待你的确认"
            } else {
                "另一段对话正在后台执行任务"
            },
            color = colors.accent,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "返回查看 ›",
            color = colors.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun TopCircleButton(
    contentDescription: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .semantics {
                if (contentDescription.isNotEmpty()) this.contentDescription = contentDescription
            }
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        content()
    }
}
