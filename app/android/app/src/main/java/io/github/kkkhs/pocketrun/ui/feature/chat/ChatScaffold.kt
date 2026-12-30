package io.github.kkkhs.pocketrun.ui.feature.chat

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerState
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.feature.sheets.ComposerToolsSheet

@Composable
internal fun ChatScaffold(
    state: ChatUiState,
    drawerState: DrawerState,
    listState: LazyListState,
    autoFollowBottom: Boolean,
    voiceListening: Boolean,
    voicePartial: String,
    toastMessage: String?,
    activity: Activity?,
    onAutoFollowChanged: (Boolean) -> Unit,
    onDismissKeyboard: () -> Unit,
    onOpenDrawer: () -> Unit,
    onCloseDrawer: () -> Unit,
    onJumpToBottom: () -> Unit,
    onApproveWithHaptics: (String) -> Unit,
    onToggleVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenModelSwitcher: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onLaunchQuickPopup: () -> Unit,
    onAction: (ChatAction) -> Unit,
) {
    val colors = LocalPocketColors.current

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ChatDrawerSheet(
                state = state,
                colors = colors,
                onNewConversation = { onAction(ChatAction.CreateNewConversation) },
                onQueryChanged = { onAction(ChatAction.UpdateDrawerQuery(it)) },
                onClearQuery = { onAction(ChatAction.ClearDrawerQuery) },
                onSelectConversation = { id -> onAction(ChatAction.SelectConversation(id, closeDrawer = true)) },
                onRequestDeleteConversation = { conv -> onAction(ChatAction.RequestDeleteConversation(conv)) },
                onOpenTasks = {
                    onDismissKeyboard()
                    onCloseDrawer()
                    onOpenTasks()
                },
                onOpenFiles = {
                    onCloseDrawer()
                    onOpenFiles()
                },
                onOpenLiveScreen = {
                    onCloseDrawer()
                    onOpenLiveScreen()
                },
                onOpenSettings = {
                    onCloseDrawer()
                    onOpenSettings()
                },
                onLaunchQuickPopup = {
                    onCloseDrawer()
                    onLaunchQuickPopup()
                },
                onOpenDiagnostics = {
                    onCloseDrawer()
                    onOpenDiagnostics()
                },
            )
        },
    ) {
        val bgModifier = if (state.showWelcome) {
            Modifier.background(
                Brush.verticalGradient(
                    0.0f to colors.welcomeMistTop,
                    0.62f to colors.welcomeMistTop,
                    1.0f to colors.welcomeMistBottom,
                ),
            )
        } else {
            Modifier.background(colors.background)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(bgModifier),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                ChatTopBar(
                    activeProfileLabel = state.activeProfileLabel,
                    unreadInboxCount = state.unreadInboxCount,
                    colors = colors,
                    onOpenDrawer = onOpenDrawer,
                    onOpenModelSwitcher = {
                        onDismissKeyboard()
                        onOpenModelSwitcher()
                    },
                    onNewChat = { onAction(ChatAction.CreateNewConversation) },
                )

                if (state.hasOtherActiveConversation) {
                    OtherConversationActiveBanner(
                        phase = state.chatRuntime.phase,
                        colors = colors,
                        onReturnToActive = {
                            state.chatRuntime.conversationId?.let { id ->
                                onAction(ChatAction.SelectConversation(id))
                            }
                        },
                    )
                }

                if (state.showWelcome) {
                    WelcomeStage(
                        colors = colors,
                        unreadInboxCount = state.unreadInboxCount,
                        pendingInboxCount = state.pendingInboxCount,
                        enabledScheduledCount = state.enabledScheduledCount,
                        onOpenInbox = {
                            onDismissKeyboard()
                            onOpenTasks()
                        },
                        onPickImage = { onAction(ChatAction.RequestGalleryPick) },
                        onPickPrompt = { prompt -> onAction(ChatAction.SendPrompt(prompt, activity)) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ChatMessageList(
                        state = state,
                        colors = colors,
                        listState = listState,
                        autoFollowBottom = autoFollowBottom,
                        activity = activity,
                        onAutoFollowChanged = onAutoFollowChanged,
                        onDismissKeyboard = onDismissKeyboard,
                        onJumpToBottom = onJumpToBottom,
                        onApproveWithHaptics = onApproveWithHaptics,
                        onRejectApproval = { nonce -> onAction(ChatAction.DecideApproval(nonce, approve = false)) },
                        onOpenMemory = onOpenMemory,
                        onOpenArtifact = onOpenArtifact,
                        onOpenVirtualDisplay = onOpenVirtualDisplay,
                        onOpenModelSwitcher = onOpenModelSwitcher,
                        onAction = onAction,
                        modifier = Modifier.weight(1f),
                    )
                }

                ChatComposer(
                    state = state,
                    colors = colors,
                    voiceListening = voiceListening,
                    voicePartial = voicePartial,
                    onDraftChanged = { onAction(ChatAction.UpdateDraft(it)) },
                    onRemoveAttachedImage = { onAction(ChatAction.RemoveAttachedImage) },
                    onOpenTools = { onAction(ChatAction.OpenToolsSheet) },
                    onPickImage = { onAction(ChatAction.RequestGalleryPick) },
                    onOpenTasks = {
                        onDismissKeyboard()
                        onOpenTasks()
                    },
                    onOpenLiveScreen = {
                        onDismissKeyboard()
                        onOpenLiveScreen()
                    },
                    onOpenVirtualDisplay = { id ->
                        onDismissKeyboard()
                        onOpenVirtualDisplay(id)
                    },
                    onOpenWireless = {
                        onDismissKeyboard()
                        onOpenWireless()
                    },
                    onSend = { onAction(ChatAction.SendPrompt(activity = activity)) },
                    onCancelTurn = { onAction(ChatAction.CancelTurn) },
                    onToggleVoice = onToggleVoice,
                    onStopVoice = onStopVoice,
                    onAcceptClipboard = { onAction(ChatAction.AcceptClipboardSuggestion(activity)) },
                    onDismissClipboard = { onAction(ChatAction.DismissClipboardSuggestion) },
                )
            }

            AnimatedVisibility(
                visible = toastMessage != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(180)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 58.dp, start = 20.dp, end = 20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .shadow(6.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x24000000))
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.text)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(toastMessage.orEmpty(), color = colors.background, fontSize = 12.5.sp)
                }
            }
        }
    }

    state.pendingDeleteConv?.let { target ->
        AlertDialog(
            onDismissRequest = { onAction(ChatAction.CancelDeleteConversation) },
            containerColor = colors.surface,
            title = { Text("删除这段对话？", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "「${target.title.ifBlank { "新对话" }}」删除后将无法恢复。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { onAction(ChatAction.ConfirmDeleteConversation) }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(ChatAction.CancelDeleteConversation) }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    if (state.showToolsSheet) {
        ComposerToolsSheet(
            state = state.composerToolsState,
            onToggleMemory = { enabled -> onAction(ChatAction.ToggleIncludeMemory(enabled)) },
            onSelectApprovalMode = { mode -> onAction(ChatAction.SelectApprovalMode(mode)) },
            onPickGallery = { onAction(ChatAction.RequestGalleryPick) },
            onTakePhoto = { onAction(ChatAction.RequestCameraCapture) },
            onOpenLiveScreen = onOpenLiveScreen,
            onOpenFiles = onOpenFiles,
            onOpenTasks = onOpenTasks,
            onOpenMemory = onOpenMemory,
            onLaunchQuickPopup = onLaunchQuickPopup,
            onDismiss = { onAction(ChatAction.DismissToolsSheet) },
        )
    }
}
