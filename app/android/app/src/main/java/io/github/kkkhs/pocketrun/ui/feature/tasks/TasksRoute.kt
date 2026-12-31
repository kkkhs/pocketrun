package io.github.kkkhs.pocketrun.ui.feature.tasks

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.ui.theme.ChevronIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PlusIcon
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.ApprovalCard
import io.github.kkkhs.pocketrun.ui.components.ApprovalCardStyle
import kotlinx.coroutines.delay

@Composable
internal fun TasksRoute(
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
) {
    val viewModel: TasksViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var toast by remember { mutableStateOf<String?>(null) }
    var toastNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is TasksUiEffect.ShowToast -> {
                    toast = effect.message
                    toastNonce++
                }
                is TasksUiEffect.OpenConversation -> onOpenConversation(effect.conversationId)
            }
        }
    }

    LaunchedEffect(toastNonce) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    TasksScreenContent(
        state = state,
        toast = toast,
        activity = activity,
        onBack = onBack,
        onOpenConversation = onOpenConversation,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun TasksScreenContent(
    state: TasksUiState,
    toast: String?,
    activity: Activity?,
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onAction: (TasksAction) -> Unit,
) {
    val colors = LocalPocketColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            TasksTopBar(
                state = state,
                colors = colors,
                onBack = onBack,
                onNewTask = { onAction(TasksAction.OpenCreateSheet) },
            )

            // Clean 2-tab segmented switcher: 今日动态 | 定时助手
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp)
                    .semantics { testTagsAsResourceId = true },
            ) {
                MissionTabPill(
                    label = if (state.pendingCount > 0) "今日动态 (${state.pendingCount})" else "今日动态",
                    selected = state.activeTab == MissionTab.INBOX,
                    hasDot = state.unreadCount > 0,
                    colors = colors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tasks_tab_inbox"),
                    onClick = { onAction(TasksAction.SelectTab(MissionTab.INBOX)) },
                )
                MissionTabPill(
                    label = if (state.enabledTaskCount > 0) "定时助手 (${state.enabledTaskCount})" else "定时助手",
                    selected = state.activeTab == MissionTab.SCHEDULES,
                    hasDot = false,
                    colors = colors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tasks_tab_schedules"),
                    onClick = { onAction(TasksAction.SelectTab(MissionTab.SCHEDULES)) },
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                // Live pending approval / active run card — always surfaced on top when active!
                val pendingApproval = state.chatRuntime.pendingApproval
                if (state.chatRuntime.phase == ChatPhase.WAITING_APPROVAL && pendingApproval != null) {
                    item(key = "live-approval") {
                        ApprovalCard(
                            approval = pendingApproval,
                            colors = colors,
                            style = ApprovalCardStyle.PROMINENT,
                            onReject = { nonce -> onAction(TasksAction.DecideApproval(nonce, false)) },
                            onApprove = { nonce -> onAction(TasksAction.DecideApproval(nonce, true)) },
                        )
                    }
                } else if (state.isActiveTurn) {
                    item(key = "active-run") {
                        ActiveRunBanner(
                            state = state,
                            colors = colors,
                            onOpenActive = { state.chatRuntime.conversationId?.let(onOpenConversation) ?: onBack() },
                            onStop = { onAction(TasksAction.CancelActiveTurn) },
                        )
                    }
                }

                if (state.activeTab == MissionTab.INBOX) {
                    inboxTabSection(
                        state = state,
                        colors = colors,
                        activity = activity,
                        onAction = onAction,
                    )
                } else {
                    schedulesTabSection(
                        state = state,
                        colors = colors,
                        activity = activity,
                        onOpenConversation = onOpenConversation,
                        onAction = onAction,
                    )
                }
            }
        }

        // Floating toast overlay (zero layout shift for cards and buttons)
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 22.dp, start = 20.dp, end = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .shadow(6.dp, RoundedCornerShape(99.dp), ambientColor = Color(0x24000000))
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.text)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(toast.orEmpty(), color = colors.background, fontSize = 12.5.sp)
            }
        }
    }

    state.pendingDeleteTask?.let { target ->
        AlertDialog(
            onDismissRequest = { onAction(TasksAction.CancelDeleteTask) },
            containerColor = colors.surface,
            title = { Text("删除定时助手？", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "删除「${target.title}」后，系统闹钟将停止按时自动唤醒执行。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { onAction(TasksAction.ConfirmDeleteTask) }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(TasksAction.CancelDeleteTask) }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    if (state.showCreateSheet || state.editingTask != null) {
        CreateScheduledTaskSheet(
            colors = colors,
            initialTask = state.editingTask,
            onDismiss = { onAction(TasksAction.DismissTaskSheet) },
            onSave = { title, prompt, kind, hour, minute, intervalHours ->
                onAction(TasksAction.SaveScheduledTask(title, prompt, kind, hour, minute, intervalHours))
            },
        )
    }
}

@Composable
private fun TasksTopBar(
    state: TasksUiState,
    colors: PocketRunColors,
    onBack: () -> Unit,
    onNewTask: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
        ) {
            ChevronIcon(colors.text, "left", 16.dp)
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text("动态与任务", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                text = when {
                    state.unreadCount > 0 -> "${state.unreadCount} 条未读动态 · ${state.enabledTaskCount} 个定时助手运行中"
                    state.pendingCount > 0 -> "${state.pendingCount} 项待处理 · ${state.enabledTaskCount} 个定时助手运行中"
                    state.enabledTaskCount > 0 -> "今日已清零 · ${state.enabledTaskCount} 个定时助手运行中"
                    else -> "集中查看今日简报、调研产出与定时助手"
                },
                color = colors.muted,
                fontSize = 12.sp,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(colors.accent)
                .clickable(onClick = onNewTask)
                .padding(horizontal = 13.dp, vertical = 8.dp),
        ) {
            PlusIcon(Color.White, 14.dp)
            Text("新建", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ActiveRunBanner(
    state: TasksUiState,
    colors: PocketRunColors,
    onOpenActive: () -> Unit,
    onStop: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenActive)
            .padding(14.dp),
    ) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(colors.accent))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (state.chatRuntime.phase == ChatPhase.TOOL_EXECUTING) {
                    "助手正在执行第 ${state.chatRuntime.activeTools.size + 1} 步…"
                } else {
                    "助手正在生成回复…"
                },
                color = colors.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text("点击返回对话查看实时进展", color = colors.textSecondary, fontSize = 12.sp)
        }
        Text(
            text = "停止",
            color = colors.danger,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(colors.dangerSoft)
                .clickable(onClick = onStop)
                .padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun MissionTabPill(
    label: String,
    selected: Boolean,
    hasDot: Boolean,
    colors: PocketRunColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) colors.surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 8.dp),
    ) {
        if (hasDot) {
            Box(
                modifier = Modifier
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            color = if (selected) colors.accent else colors.muted,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
