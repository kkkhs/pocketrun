package io.github.kkkhs.pocketrun.ui.feature.chat

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.ui.theme.CloseIcon
import io.github.kkkhs.pocketrun.ui.theme.CopyIcon
import io.github.kkkhs.pocketrun.ui.theme.GlobeIcon
import io.github.kkkhs.pocketrun.ui.theme.InboxIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.ShieldIcon
import io.github.kkkhs.pocketrun.ui.components.formatByteSize

@Composable
internal fun VoiceListeningBanner(
    voicePartial: String,
    colors: PocketRunColors,
    onStopVoice: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.dangerSoft)
            .border(1.dp, colors.danger.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.danger),
        )
        Text(
            text = if (voicePartial.isBlank()) "正在聆听，请说话…" else voicePartial,
            color = colors.danger,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "完成",
            color = colors.danger,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface)
                .clickable(onClick = onStopVoice)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun ClipboardSuggestionChip(
    tip: ClipboardSuggestion,
    colors: PocketRunColors,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .clickable(onClick = onAccept)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (tip.isUrl) GlobeIcon(colors.accent, 14.dp) else CopyIcon(colors.accent, 14.dp)
        Text(
            text = tip.label,
            color = colors.accent,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onDismiss)
                .padding(3.dp),
        ) {
            CloseIcon(colors.accent.copy(alpha = 0.7f), 11.dp)
        }
    }
}

@Composable
internal fun AttachedImagePreviewStrip(
    photo: ChatImageAttachment,
    colors: PocketRunColors,
    onRemove: () -> Unit,
) {
    val thumbBmp = remember(photo.localPath) {
        runCatching { BitmapFactory.decodeFile(photo.localPath) }.getOrNull()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceAlt)
            .padding(8.dp),
    ) {
        if (thumbBmp != null) {
            Image(
                bitmap = thumbBmp.asImageBitmap(),
                contentDescription = "待发送图片预览",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("已附加图片", color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "${photo.width}×${photo.height} · ${formatByteSize(photo.bytes.toLong())}",
                color = colors.muted,
                fontSize = 11.5.sp,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(colors.surface)
                .clickable(onClick = onRemove),
        ) {
            CloseIcon(colors.muted, 11.dp)
        }
    }
}

@Composable
internal fun ComposerCapabilityPills(
    state: ChatUiState,
    colors: PocketRunColors,
    onOpenTasks: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenWireless: () -> Unit,
    onOpenTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier.horizontalScroll(rememberScrollState()),
    ) {
        val hasInboxAlert = state.unreadInboxCount > 0
        val hasActiveHub = hasInboxAlert || state.enabledScheduledCount > 0 || state.pendingInboxCount > 0
        val hubLabel = when {
            state.unreadInboxCount > 0 -> "动态·${state.unreadInboxCount}"
            state.pendingInboxCount > 0 -> "动态·${state.pendingInboxCount}"
            state.enabledScheduledCount > 0 -> "定时·${state.enabledScheduledCount}"
            else -> "动态"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(if (hasActiveHub) colors.accentSoft else colors.surfaceAlt)
                .clickable(onClick = onOpenTasks)
                .padding(horizontal = 9.dp, vertical = 6.dp),
        ) {
            if (hasInboxAlert) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(colors.accent))
            } else {
                InboxIcon(if (hasActiveHub) colors.accent else colors.textSecondary, 12.dp)
            }
            Text(
                text = hubLabel,
                color = if (hasActiveHub) colors.accent else colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        val liveReady = state.liveScreenActive || state.accessibilityConnected
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(if (liveReady) colors.accentSoft else colors.surfaceAlt)
                .clickable(onClick = onOpenLiveScreen)
                .padding(horizontal = 9.dp, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.liveScreenActive -> colors.accent
                            state.accessibilityConnected -> colors.online
                            else -> colors.muted
                        },
                    ),
            )
            Text(
                text = if (state.liveScreenActive) "看屏中" else "看屏",
                color = if (liveReady) colors.accent else colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        val activeVdId = state.readiness.virtualDisplayId
        val virtualDisplayReady = state.readiness.virtualDisplayReady && activeVdId != null
        if (virtualDisplayReady || state.developerMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (virtualDisplayReady) colors.accentSoft else colors.surfaceAlt)
                    .clickable {
                        if (activeVdId != null) onOpenVirtualDisplay(activeVdId) else onOpenWireless()
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (virtualDisplayReady) colors.online else colors.muted),
                )
                Text(
                    text = "分身",
                    color = if (virtualDisplayReady) colors.accent else colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (state.developerMode && state.approvalMode != ChatApprovalMode.ASK_SENSITIVE) {
            val modeTag = if (state.approvalMode == ChatApprovalMode.TURBO) "全自动" else "免批"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onOpenTools)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                ShieldIcon(colors.textSecondary, 11.dp)
                Text(modeTag, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
