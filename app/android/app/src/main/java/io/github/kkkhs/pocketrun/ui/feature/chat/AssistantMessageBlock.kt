package io.github.kkkhs.pocketrun.ui.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.ui.theme.CheckIcon
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.CopyIcon
import io.github.kkkhs.pocketrun.ui.theme.FolderIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.components.MarkdownView
import io.github.kkkhs.pocketrun.ui.theme.RefreshIcon
import io.github.kkkhs.pocketrun.ui.theme.ShareIcon
import io.github.kkkhs.pocketrun.ui.theme.SparkleIcon
import io.github.kkkhs.pocketrun.ui.theme.SpeakerIcon
import io.github.kkkhs.pocketrun.ui.theme.StopSquareIcon
import kotlinx.coroutines.delay

@Composable
internal fun AssistantMessageBlock(
    message: ChatMessage,
    expanded: Boolean,
    isSpeaking: Boolean,
    canRegenerate: Boolean,
    onToggleTraces: () -> Unit,
    onToggleSpeak: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onPinInbox: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenArtifact: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val artifacts = remember(message.tools) { extractArtifactPaths(message.tools) }
    val rememberedTrace = remember(message.tools) {
        message.tools.lastOrNull { it.tool == "memory.remember" }
    }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (message.tools.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleTraces)
                    .padding(vertical = 2.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(colors.online))
                Text(
                    text = "已完成 ${message.tools.size} 步操作",
                    color = colors.muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                ChevronIcon(colors.muted, if (expanded) "up" else "down", 11.dp)
            }
            if (expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .padding(12.dp),
                ) {
                    message.tools.forEachIndexed { idx, trace ->
                        Text(
                            text = "${idx + 1}. ${friendlyToolLabel(trace.tool)} · ${trace.summary}",
                            color = colors.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }

        MarkdownView(text = message.text, onCopyCode = onCopy)

        if (rememberedTrace != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.accentSoft)
                    .border(0.8.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(99.dp))
                    .clickable(onClick = onOpenMemory)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                SparkleIcon(colors.accent, 13.dp)
                Text(
                    text = rememberedTrace.summary.ifBlank { "已记住你的偏好" },
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
                Text(
                    text = "管理 ›",
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (artifacts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                artifacts.forEach { filePath ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(3.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x14000000))
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.cardElevated)
                            .clickable { onOpenArtifact(filePath) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        FolderIcon(colors.accent, 17.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(filePath, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("我的文件 · 点击预览或编辑", color = colors.muted, fontSize = 12.sp)
                        }
                        ChevronIcon(colors.muted, "right", 12.dp)
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(top = 2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onCopy(message.text)
                        copied = true
                    }
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                if (copied) {
                    CheckIcon(colors.online, 13.dp)
                    Text("已复制", color = colors.online, fontSize = 12.5.sp)
                } else {
                    CopyIcon(colors.muted, 13.dp)
                    Text("复制", color = colors.muted, fontSize = 12.5.sp)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleSpeak)
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                if (isSpeaking) {
                    StopSquareIcon(colors.accent, 11.dp)
                    Text("停止朗读", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                } else {
                    SpeakerIcon(colors.muted, 13.dp)
                    Text("朗读", color = colors.muted, fontSize = 12.5.sp)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onShare(message.text) }
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                ShareIcon(colors.muted, 13.dp)
                Text("分享", color = colors.muted, fontSize = 12.5.sp)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onPinInbox)
                    .padding(vertical = 3.dp, horizontal = 3.dp),
            ) {
                InboxIcon(colors.muted, 13.dp)
                Text("存动态", color = colors.muted, fontSize = 12.5.sp)
            }
            if (canRegenerate) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRegenerate)
                        .padding(vertical = 3.dp, horizontal = 3.dp),
                ) {
                    RefreshIcon(colors.muted, 13.dp)
                    Text("重说", color = colors.muted, fontSize = 12.5.sp)
                }
            }
        }
    }
}
