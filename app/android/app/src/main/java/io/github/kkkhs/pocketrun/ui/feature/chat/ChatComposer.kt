package io.github.kkkhs.pocketrun.ui.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.ui.theme.ArrowUpIcon
import io.github.kkkhs.pocketrun.ui.theme.ImageIcon
import io.github.kkkhs.pocketrun.ui.theme.MicIcon
import io.github.kkkhs.pocketrun.ui.theme.PlusIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.StopSquareIcon

@Composable
internal fun ChatComposer(
    state: ChatUiState,
    colors: PocketRunColors,
    voiceListening: Boolean,
    voicePartial: String,
    onDraftChanged: (String) -> Unit,
    onRemoveAttachedImage: () -> Unit,
    onOpenTools: () -> Unit,
    onPickImage: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenWireless: () -> Unit,
    onSend: () -> Unit,
    onCancelTurn: () -> Unit,
    onToggleVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onAcceptClipboard: () -> Unit,
    onDismissClipboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (voiceListening) {
            VoiceListeningBanner(
                voicePartial = voicePartial,
                colors = colors,
                onStopVoice = onStopVoice,
            )
        }

        val clipTip = state.clipboardSuggestion
        if (!state.isActiveTurn && !voiceListening && state.draft.isEmpty() && state.attachedImage == null && clipTip != null) {
            ClipboardSuggestionChip(
                tip = clipTip,
                colors = colors,
                onAccept = onAcceptClipboard,
                onDismiss = onDismissClipboard,
            )
        }

        if (state.sendError != null) {
            Text(
                text = state.sendError,
                color = colors.danger,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(bottom = 12.dp, top = 4.dp)
                .shadow(
                    elevation = if (colors.dark) 4.dp else 8.dp,
                    shape = RoundedCornerShape(26.dp),
                    ambientColor = Color(0x18000000),
                    spotColor = Color(0x14000000),
                )
                .clip(RoundedCornerShape(26.dp))
                .background(colors.cardElevated)
                .border(1.dp, colors.border, RoundedCornerShape(26.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            state.attachedImage?.let { currentPhoto ->
                AttachedImagePreviewStrip(
                    photo = currentPhoto,
                    colors = colors,
                    onRemove = onRemoveAttachedImage,
                )
            }

            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (state.draft.isEmpty()) {
                    Text(
                        text = when {
                            state.attachedImage != null -> "问问关于这张图的问题，或直接发送…"
                            state.showWelcome -> "问我任何事，或发张图片让我看看…"
                            else -> "继续追问或下达新任务…"
                        },
                        color = colors.muted,
                        fontSize = 15.5.sp,
                    )
                }
                BasicTextField(
                    value = state.draft,
                    onValueChange = onDraftChanged,
                    maxLines = 5,
                    textStyle = TextStyle(
                        color = colors.text,
                        fontSize = 15.5.sp,
                        lineHeight = 22.sp,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_composer_input"),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .semantics { contentDescription = "更多工具" }
                        .clip(CircleShape)
                        .background(colors.surfaceAlt)
                        .clickable(onClick = onOpenTools),
                ) {
                    PlusIcon(colors.textSecondary, 17.dp)
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .semantics { contentDescription = "选择图片" }
                        .clip(CircleShape)
                        .background(if (state.attachedImage != null) colors.accentSoft else colors.surfaceAlt)
                        .clickable(onClick = onPickImage),
                ) {
                    ImageIcon(if (state.attachedImage != null) colors.accent else colors.textSecondary, 16.dp)
                }

                ComposerCapabilityPills(
                    state = state,
                    colors = colors,
                    onOpenTasks = onOpenTasks,
                    onOpenLiveScreen = onOpenLiveScreen,
                    onOpenVirtualDisplay = onOpenVirtualDisplay,
                    onOpenWireless = onOpenWireless,
                    onOpenTools = onOpenTools,
                    modifier = Modifier.weight(1f),
                )

                ComposerPrimaryButton(
                    isActiveTurn = state.isActiveTurn,
                    voiceListening = voiceListening,
                    canSend = state.canSend,
                    colors = colors,
                    onCancelTurn = onCancelTurn,
                    onStopVoice = onStopVoice,
                    onSend = onSend,
                    onToggleVoice = onToggleVoice,
                )
            }
        }
    }
}

@Composable
private fun ComposerPrimaryButton(
    isActiveTurn: Boolean,
    voiceListening: Boolean,
    canSend: Boolean,
    colors: PocketRunColors,
    onCancelTurn: () -> Unit,
    onStopVoice: () -> Unit,
    onSend: () -> Unit,
    onToggleVoice: () -> Unit,
) {
    when {
        isActiveTurn -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = "停止生成" }
                    .clip(CircleShape)
                    .background(colors.dangerSoft)
                    .clickable(onClick = onCancelTurn),
            ) {
                StopSquareIcon(colors.danger, 13.dp)
            }
        }
        voiceListening -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = "结束语音输入" }
                    .clip(CircleShape)
                    .background(colors.danger)
                    .clickable(onClick = onStopVoice),
            ) {
                StopSquareIcon(Color.White, 13.dp)
            }
        }
        canSend -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = "发送消息" }
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable(onClick = onSend),
            ) {
                ArrowUpIcon(Color.White, 17.dp)
            }
        }
        else -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = "语音输入" }
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onToggleVoice),
            ) {
                MicIcon(colors.textSecondary, 17.dp)
            }
        }
    }
}
