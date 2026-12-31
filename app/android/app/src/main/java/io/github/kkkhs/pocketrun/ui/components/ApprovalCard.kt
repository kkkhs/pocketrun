package io.github.kkkhs.pocketrun.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.PendingChatApproval
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.ShieldIcon

internal enum class ApprovalCardStyle {
    PROMINENT,
    STANDARD,
    COMPACT,
}

/**
 * Unified tool-approval card shared across Tasks, Chat, and QuickPrompt overlays.
 */
@Composable
internal fun ApprovalCard(
    approval: PendingChatApproval,
    colors: PocketRunColors,
    onReject: (String) -> Unit,
    onApprove: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: ApprovalCardStyle = ApprovalCardStyle.PROMINENT,
    title: String = when (style) {
        ApprovalCardStyle.PROMINENT -> "待你审批的操作"
        ApprovalCardStyle.STANDARD -> "需要你确认此操作"
        ApprovalCardStyle.COMPACT -> "确认执行：${approval.tool}"
    },
    detailText: String = when (style) {
        ApprovalCardStyle.COMPACT -> approval.argumentsSummary.ifBlank { approval.target }
        else -> "${approval.tool} · ${approval.argumentsSummary.ifBlank { approval.target }}"
    },
    rejectLabel: String = "拒绝",
    approveLabel: String = if (style == ApprovalCardStyle.COMPACT) "允许" else "允许执行",
) {
    val containerModifier = when (style) {
        ApprovalCardStyle.PROMINENT -> modifier
            .fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x18000000))
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardElevated)
            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .padding(14.dp)
        ApprovalCardStyle.STANDARD -> modifier
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x1A000000))
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardElevated)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(16.dp)
        ApprovalCardStyle.COMPACT -> modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceAlt)
            .padding(12.dp)
    }

    val verticalSpacing = if (style == ApprovalCardStyle.COMPACT) 8.dp else 10.dp
    val iconSize = when (style) {
        ApprovalCardStyle.PROMINENT -> 15.dp
        ApprovalCardStyle.STANDARD -> 16.dp
        ApprovalCardStyle.COMPACT -> 14.dp
    }
    val headerSpacing = if (style == ApprovalCardStyle.STANDARD) 8.dp else 6.dp
    val titleColor = if (style == ApprovalCardStyle.PROMINENT) colors.accent else colors.text
    val titleSize = when (style) {
        ApprovalCardStyle.PROMINENT -> 14.sp
        ApprovalCardStyle.STANDARD -> 15.sp
        ApprovalCardStyle.COMPACT -> 13.5.sp
    }
    val titleWeight = if (style == ApprovalCardStyle.PROMINENT) FontWeight.Bold else FontWeight.SemiBold

    Column(
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        modifier = containerModifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(headerSpacing),
        ) {
            ShieldIcon(colors.accent, iconSize)
            Text(text = title, color = titleColor, fontSize = titleSize, fontWeight = titleWeight)
        }
        Text(
            text = detailText,
            color = if (style == ApprovalCardStyle.COMPACT) colors.muted else colors.textSecondary,
            fontSize = when (style) {
                ApprovalCardStyle.PROMINENT -> 13.sp
                ApprovalCardStyle.STANDARD -> 13.5.sp
                ApprovalCardStyle.COMPACT -> 12.5.sp
            },
            lineHeight = when (style) {
                ApprovalCardStyle.PROMINENT -> 19.sp
                ApprovalCardStyle.STANDARD -> 20.sp
                ApprovalCardStyle.COMPACT -> 18.sp
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(if (style == ApprovalCardStyle.STANDARD) 10.dp else 8.dp)) {
            PillButton(
                label = rejectLabel,
                bg = if (style == ApprovalCardStyle.COMPACT) colors.surface else colors.surfaceAlt,
                fg = colors.text,
                modifier = Modifier.weight(1f),
                onClick = { onReject(approval.requestNonce) },
            )
            PillButton(
                label = approveLabel,
                bg = if (style == ApprovalCardStyle.STANDARD) colors.accentSoft else colors.accent,
                fg = if (style == ApprovalCardStyle.STANDARD) colors.accent else Color.White,
                modifier = Modifier.weight(if (style == ApprovalCardStyle.STANDARD) 1.3f else 1.2f),
                onClick = { onApprove(approval.requestNonce) },
            )
        }
    }
}
