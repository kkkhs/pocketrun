package io.github.kkkhs.pocketrun.ui.feature.chat

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.ChatRuntimeStatus
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.RefreshIcon
import io.github.kkkhs.pocketrun.ui.components.StreamingMarkdownView
import io.github.kkkhs.pocketrun.ui.components.ApprovalCard
import io.github.kkkhs.pocketrun.ui.components.ApprovalCardStyle
import io.github.kkkhs.pocketrun.ui.components.PillButton
import java.io.File

@Composable
internal fun LiveRuntimeBlock(
    runtimeState: ChatRuntimeStatus,
    isActiveTurn: Boolean,
    elapsedSec: Int,
    activeEngine: DisplayEngineKind,
    virtualDisplayId: Int?,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onContinue: () -> Unit,
    onRetry: (() -> Unit)?,
    onSwitchModel: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val pulse = rememberInfiniteTransition(label = "pulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "dotAlpha",
    )

    // Strictly gate inline virtual-screen preview behind actual app.* tool usage in THIS turn.
    val turnUsesVirtualDisplay = runtimeState.activeTools.any { it.tool.startsWith("app.") } ||
        runtimeState.pendingApproval?.tool?.startsWith("app.") == true ||
        !runtimeState.latestPreviewUri.isNullOrBlank()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (isActiveTurn) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                val statusLabel = when (runtimeState.phase) {
                    ChatPhase.WAITING_APPROVAL -> "等待你的确认"
                    ChatPhase.TOOL_EXECUTING -> "正在执行第 ${runtimeState.activeTools.size + 1} 步…"
                    else -> if (runtimeState.streamingText.isEmpty()) "正在思考…" else "正在回复…"
                }
                Text(statusLabel, color = colors.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (elapsedSec > 0) {
                    Text("${elapsedSec}s", color = colors.muted.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
        }

        if (runtimeState.activeTools.isNotEmpty() && isActiveTurn) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                runtimeState.activeTools.takeLast(4).forEach { trace ->
                    Text(
                        text = "✓ ${friendlyToolLabel(trace.tool)} · ${trace.summary}",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Inline mini virtual-screen strip ONLY when this turn actually uses a Wireless-ADB virtual display
        if (turnUsesVirtualDisplay && isActiveTurn &&
            activeEngine == DisplayEngineKind.VIRTUAL_DISPLAY &&
            virtualDisplayId != null && virtualDisplayId > 0
        ) {
            val previewBmp = remember(runtimeState.latestPreviewUri) {
                runtimeState.latestPreviewUri?.let { uriStr ->
                    runCatching {
                        val path = Uri.parse(uriStr).path ?: return@runCatching null
                        if (File(path).exists()) BitmapFactory.decodeFile(path) else null
                    }.getOrNull()
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .clickable { onOpenVirtualDisplay(virtualDisplayId) }
                    .padding(10.dp),
            ) {
                if (previewBmp != null) {
                    Image(
                        bitmap = previewBmp.asImageBitmap(),
                        contentDescription = "分身画面缩略图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 36.dp, height = 56.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("手机分身正在操作应用", color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Text("点击放大查看实时画面或手动接管", color = colors.muted, fontSize = 12.sp)
                }
                ChevronIcon(colors.muted, "right", 12.dp)
            }
        }

        val pending = runtimeState.pendingApproval
        if (runtimeState.phase == ChatPhase.WAITING_APPROVAL && pending != null) {
            ApprovalCard(
                approval = pending,
                colors = colors,
                style = ApprovalCardStyle.STANDARD,
                detailText = "${friendlyToolLabel(pending.tool)} · ${pending.argumentsSummary.ifBlank { pending.target }}",
                onReject = onReject,
                onApprove = onApprove,
            )
        }

        if (runtimeState.streamingText.isNotEmpty() && isActiveTurn) {
            StreamingMarkdownView(
                text = runtimeState.streamingText,
                streaming = runtimeState.phase == ChatPhase.STREAMING,
                onCopyCode = onCopyCode,
            )
        }

        if (runtimeState.phase == ChatPhase.BUDGET_EXHAUSTED) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(
                    text = runtimeState.errorMessage ?: "本轮进度已自动保存",
                    color = colors.text,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                PillButton(
                    label = "继续执行",
                    bg = colors.accent,
                    fg = Color.White,
                    onClick = onContinue,
                )
            }
        }

        if (runtimeState.phase == ChatPhase.FAILED && !runtimeState.errorMessage.isNullOrBlank()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.dangerSoft)
                    .border(1.dp, colors.danger.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = runtimeState.errorMessage,
                    color = colors.danger,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onRetry != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surface)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            RefreshIcon(colors.text, 12.dp)
                            Text("重试", color = colors.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        text = "切换模型",
                        color = colors.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surface)
                            .clickable(onClick = onSwitchModel)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
