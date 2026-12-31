package io.github.kkkhs.pocketrun.ui.feature.quickprompt

import android.app.Activity
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.ui.components.ApprovalCard
import io.github.kkkhs.pocketrun.ui.components.ApprovalCardStyle
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.StreamingMarkdownView
import io.github.kkkhs.pocketrun.ui.components.formatByteSize
import io.github.kkkhs.pocketrun.ui.theme.ArrowUpIcon
import io.github.kkkhs.pocketrun.ui.theme.CloseIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunBrandMark
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import io.github.kkkhs.pocketrun.ui.theme.StopSquareIcon
import kotlinx.coroutines.delay

@Composable
internal fun QuickPromptOverlay(
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    initialText: String,
    initialImageUriString: String?,
    onDismiss: () -> Unit,
    onExpandFullApp: () -> Unit,
) {
    val viewModel: QuickPromptViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        viewModel.onAction(QuickPromptAction.Initialize(initialText, initialImageUriString))
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                QuickPromptEffect.DismissKeyboard -> {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                }
            }
        }
    }

    QuickPromptOverlayContent(
        state = state,
        focusRequester = focusRequester,
        activity = activity,
        onDismiss = onDismiss,
        onExpandFullApp = onExpandFullApp,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun QuickPromptOverlayContent(
    state: QuickPromptUiState,
    focusRequester: FocusRequester,
    activity: Activity?,
    onDismiss: () -> Unit,
    onExpandFullApp: () -> Unit,
    onAction: (QuickPromptAction) -> Unit,
) {
    PocketRunTheme(preference = state.themePreference) {
        val colors = LocalPocketColors.current
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .imePadding()
                .navigationBarsPadding(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .shadow(16.dp, RoundedCornerShape(26.dp), ambientColor = Color(0x33000000))
                    .clip(RoundedCornerShape(26.dp))
                    .background(colors.surface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PocketRunBrandMark(size = 28.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("PocketRun 快捷助手", color = colors.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (state.displayReady) {
                                "手机分身已就绪 · 可后台操控应用"
                            } else {
                                "发完即可切回原应用，任务栏看进度"
                            },
                            color = if (state.displayReady) colors.online else colors.muted,
                            fontSize = 11.5.sp,
                        )
                    }
                    Text(
                        text = "全屏",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.accentSoft)
                            .clickable(onClick = onExpandFullApp)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    CircleCloseButton(colors = colors, onClick = onDismiss)
                }

                if (state.sentInThisPopup || state.isActive) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (state.isActive) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = when (state.chatRuntime.phase) {
                                        ChatPhase.WAITING_APPROVAL -> "等待确认操作"
                                        ChatPhase.TOOL_EXECUTING -> "正在执行第 ${state.chatRuntime.activeTools.size + 1} 步…"
                                        else -> "正在生成回复…"
                                    },
                                    color = colors.accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "切到后台继续 ›",
                                    color = colors.muted,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.clickable(onClick = onDismiss),
                                )
                            }
                        }

                        val pending = state.chatRuntime.pendingApproval
                        if (state.chatRuntime.phase == ChatPhase.WAITING_APPROVAL && pending != null) {
                            ApprovalCard(
                                approval = pending,
                                colors = colors,
                                style = ApprovalCardStyle.COMPACT,
                                onReject = { nonce -> onAction(QuickPromptAction.DecideApproval(nonce, false)) },
                                onApprove = { nonce -> onAction(QuickPromptAction.DecideApproval(nonce, true)) },
                            )
                        }

                        if (state.chatRuntime.streamingText.isNotEmpty()) {
                            StreamingMarkdownView(
                                text = state.chatRuntime.streamingText,
                                streaming = state.chatRuntime.phase == ChatPhase.STREAMING,
                                onCopyCode = { code -> onAction(QuickPromptAction.CopyCode(code)) },
                            )
                        }
                    }
                }

                if (state.error != null) {
                    Text(state.error, color = colors.danger, fontSize = 12.5.sp)
                }

                state.attachedImage?.let { currentPhoto ->
                    val thumb = remember(currentPhoto.localPath) {
                        runCatching { BitmapFactory.decodeFile(currentPhoto.localPath) }.getOrNull()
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
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = "已分享的图片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("已附带分享图片", color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${currentPhoto.width}×${currentPhoto.height} · ${formatByteSize(currentPhoto.bytes.toLong())}",
                                color = colors.muted,
                                fontSize = 11.5.sp,
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(colors.surface)
                                .clickable { onAction(QuickPromptAction.RemoveAttachedImage) },
                        ) {
                            CloseIcon(colors.muted, 10.dp)
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.surfaceAlt)
                        .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (state.draft.isEmpty()) {
                            Text(
                                text = if (state.attachedImage != null) {
                                    "问问关于这张图的问题，或直接发送…"
                                } else {
                                    "直接吩咐一句，或粘贴一段文字…"
                                },
                                color = colors.muted,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = state.draft,
                            onValueChange = { onAction(QuickPromptAction.UpdateDraft(it)) },
                            maxLines = 4,
                            textStyle = TextStyle(color = colors.text, fontSize = 15.sp, lineHeight = 21.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    if (state.isActive) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.dangerSoft)
                                .clickable { onAction(QuickPromptAction.CancelTurn) },
                        ) {
                            StopSquareIcon(colors.danger, 13.dp)
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (state.canSend) colors.accent else colors.border)
                                .clickable(enabled = state.canSend) {
                                    onAction(QuickPromptAction.Send(activity))
                                },
                        ) {
                            ArrowUpIcon(Color.White, 17.dp)
                        }
                    }
                }
            }
        }
    }
}
