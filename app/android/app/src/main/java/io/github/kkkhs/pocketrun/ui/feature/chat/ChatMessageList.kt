package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ChatMessage
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.ui.theme.ArrowDownIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import java.io.File
import kotlin.math.abs

internal suspend fun LazyListState.scrollChatToBottom(smooth: Boolean) {
    val total = layoutInfo.totalItemsCount
    if (total <= 0) return
    val lastIndex = total - 1
    val layout = layoutInfo
    val lastVisible = layout.visibleItemsInfo.lastOrNull()
    if (lastVisible != null && lastVisible.index == lastIndex) {
        val overflow = (lastVisible.offset + lastVisible.size) - layout.viewportEndOffset
        if (overflow > 0) {
            if (smooth) animateScrollBy(overflow.toFloat()) else scrollBy(overflow.toFloat())
        }
    } else {
        if (smooth) animateScrollToItem(lastIndex) else scrollToItem(lastIndex)
        val after = layoutInfo.visibleItemsInfo.lastOrNull()
        if (after != null) {
            val overflow = (after.offset + after.size) - layoutInfo.viewportEndOffset
            if (overflow > 0) scrollBy(overflow.toFloat())
        }
    }
}

@Composable
internal fun ChatMessageList(
    state: ChatUiState,
    colors: PocketRunColors,
    listState: LazyListState,
    autoFollowBottom: Boolean,
    activity: Activity?,
    onAutoFollowChanged: (Boolean) -> Unit,
    onDismissKeyboard: () -> Unit,
    onJumpToBottom: () -> Unit,
    onApproveWithHaptics: (String) -> Unit,
    onRejectApproval: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenModelSwitcher: () -> Unit,
    onAction: (ChatAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAtBottom by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = layout.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= total - 1 &&
                (lastVisible.offset + lastVisible.size) <= (layout.viewportEndOffset + 72)
        }
    }

    val chatScrollConnection = remember(onAutoFollowChanged, onDismissKeyboard) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    // Dragging down (available.y > 0) scrolls chat upward toward earlier content:
                    // immediately pause auto-follow so streaming never fights the user's thumb.
                    if (available.y > 4f) {
                        onAutoFollowChanged(false)
                    }
                    if (abs(available.y) > 8f) {
                        onDismissKeyboard()
                    }
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(isAtBottom, listState.isScrollInProgress) {
        if (!listState.isScrollInProgress && isAtBottom) {
            onAutoFollowChanged(true)
        }
    }

    LaunchedEffect(
        state.activeConversation?.id,
        state.messages.size,
        state.chatRuntime.streamingText.length,
        state.chatRuntime.activeTools.size,
        state.chatRuntime.pendingApproval?.requestNonce,
    ) {
        if (state.showWelcome || !autoFollowBottom || listState.isScrollInProgress) return@LaunchedEffect
        runCatching { listState.scrollChatToBottom(smooth = false) }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 14.dp,
                bottom = 52.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(chatScrollConnection),
        ) {
            items(state.messages, key = { it.id }) { msg ->
                if (msg.role == "user") {
                    UserMessageBubble(message = msg, colors = colors)
                } else {
                    val lastAssistantId = state.messages.lastOrNull { it.role != "user" }?.id
                    val isLatestAssistant = msg.id == lastAssistantId && !state.isActiveTurn
                    val prevUserMsg = remember(state.messages, msg.id) {
                        val idx = state.messages.indexOfFirst { it.id == msg.id }
                        if (idx > 0) state.messages.subList(0, idx).lastOrNull { it.role == "user" } else null
                    }
                    AssistantMessageBlock(
                        message = msg,
                        expanded = msg.id in state.expandedTraces,
                        isSpeaking = state.speakingItemId == msg.id,
                        canRegenerate = isLatestAssistant && prevUserMsg != null &&
                            (prevUserMsg.text.isNotBlank() || !prevUserMsg.imagePath.isNullOrBlank()),
                        onToggleTraces = { onAction(ChatAction.ToggleTraces(msg.id)) },
                        onToggleSpeak = { onAction(ChatAction.ToggleSpeak(msg.id, msg.text)) },
                        onCopy = { content -> onAction(ChatAction.CopyText(content)) },
                        onShare = { content -> onAction(ChatAction.ShareText(activity, content)) },
                        onPinInbox = { onAction(ChatAction.PinToInbox(msg.text)) },
                        onRegenerate = {
                            prevUserMsg?.let { prev ->
                                onAction(ChatAction.RegenerateFromMessage(prev, activity))
                            }
                        },
                        onOpenMemory = onOpenMemory,
                        onOpenArtifact = onOpenArtifact,
                    )
                }
            }

            if (state.runtimeBelongsToActive &&
                (state.isActiveTurn || state.chatRuntime.phase == ChatPhase.BUDGET_EXHAUSTED ||
                    state.chatRuntime.phase == ChatPhase.FAILED)
            ) {
                val hasLastUser = state.messages.any { it.role == "user" }
                item(key = "live-runtime") {
                    LiveRuntimeBlock(
                        runtimeState = state.chatRuntime,
                        isActiveTurn = state.isActiveTurn,
                        elapsedSec = state.elapsedSec,
                        activeEngine = state.readiness.activeEngine,
                        virtualDisplayId = state.readiness.virtualDisplayId,
                        onApprove = onApproveWithHaptics,
                        onReject = onRejectApproval,
                        onContinue = { onAction(ChatAction.ContinueAfterBudget(activity)) },
                        onRetry = if (hasLastUser) {
                            { onAction(ChatAction.RetryLastUserMessage(activity)) }
                        } else {
                            null
                        },
                        onSwitchModel = {
                            onDismissKeyboard()
                            onOpenModelSwitcher()
                        },
                        onOpenVirtualDisplay = onOpenVirtualDisplay,
                        onCopyCode = { content -> onAction(ChatAction.CopyText(content)) },
                    )
                }
            }
        }

        val showJumpBottom = !isAtBottom
        AnimatedVisibility(
            visible = showJumpBottom,
            enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.85f),
            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp),
        ) {
            val streamingPaused = state.isActiveTurn && !autoFollowBottom
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .shadow(6.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x22000000))
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.cardElevated)
                    .border(1.dp, colors.border, RoundedCornerShape(99.dp))
                    .clickable(onClick = onJumpToBottom)
                    .padding(
                        horizontal = if (streamingPaused) 13.dp else 10.dp,
                        vertical = 8.dp,
                    ),
            ) {
                if (streamingPaused) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
                ArrowDownIcon(if (streamingPaused) colors.accent else colors.text, 15.dp)
                if (streamingPaused) {
                    Text(
                        text = "回到底部 · 生成中",
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(
    message: ChatMessage,
    colors: PocketRunColors,
) {
    val userPhotoBmp = remember(message.imagePath) {
        message.imagePath?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(path) else null
            }.getOrNull()
        }
    }
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (userPhotoBmp != null) {
            Image(
                bitmap = userPhotoBmp.asImageBitmap(),
                contentDescription = "已发送的图片",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.surfaceAlt)
                    .border(0.8.dp, colors.border, RoundedCornerShape(18.dp)),
            )
        }
        Box(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.userBubble)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Text(
                text = message.text,
                color = colors.text,
                fontSize = 15.5.sp,
                lineHeight = 23.sp,
            )
        }
    }
}
