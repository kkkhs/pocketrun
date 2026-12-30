package io.github.kkkhs.pocketrun.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.taskhost.AgentInboxCodec
import io.github.kkkhs.pocketrun.taskhost.AgentInboxItem
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.taskhost.InboxItemKind
import io.github.kkkhs.pocketrun.taskhost.InboxItemStatus
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.taskhost.ScheduledTaskClock
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class MissionTab { INBOX, SCHEDULES }
private enum class InboxFilter(val label: String) { PENDING("待处理"), TODAY("今天"), ALL("全部") }

private data class BotTemplate(
    val title: String,
    val subtitle: String,
    val prompt: String,
    val kind: ScheduleKind,
    val hour: Int,
    val minute: Int,
    val intervalHours: Int = 4,
)

private val BUILTIN_TEMPLATES = listOf(
    BotTemplate(
        title = "每日 AI 与科技早报",
        subtitle = "每天 08:30 · 联网检索近 24 小时要闻",
        prompt = "请使用联网搜索，整理最近 24 小时最值得关注的 5 条 AI 与科技行业动态。每条包含简短标题、核心要点和参考来源链接，用清晰易读的 Markdown 输出。",
        kind = ScheduleKind.DAILY,
        hour = 8,
        minute = 30,
    ),
    BotTemplate(
        title = "热点资讯巡检",
        subtitle = "每 4 小时 · 跟踪科技与行业新变化",
        prompt = "请联网检索当前最新的 AI 大模型与移动生态热点，提炼 3 条最新进展或发布动态，若无重大新变化请简明说明。",
        kind = ScheduleKind.INTERVAL_HOURS,
        hour = 9,
        minute = 0,
        intervalHours = 4,
    ),
    BotTemplate(
        title = "晚间复盘与明日待办",
        subtitle = "每天 21:30 · 结合记忆与文件生成计划",
        prompt = "请先查看我的工作区文件（如有待办或笔记请读取），结合我的个人偏好记忆，为我整理今天的简短复盘和明天最值得优先推进的 3 项行动计划。",
        kind = ScheduleKind.DAILY,
        hour = 21,
        minute = 30,
    ),
)

@Composable
internal fun TasksScreen(
    runtime: PocketRunRuntime,
    activity: Activity?,
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val tasks by runtime.agent.scheduledTasks.collectAsState()
    val inboxItems by runtime.agent.inboxItems.collectAsState()
    val chatRuntime by runtime.agent.chatRuntime.collectAsState()
    val speakingItemId by runtime.agent.speakingItemId.collectAsState()

    var activeTab by remember { mutableStateOf(MissionTab.INBOX) }
    var inboxFilter by remember { mutableStateOf(InboxFilter.PENDING) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<ScheduledTask?>(null) }
    var pendingDeleteTask by remember { mutableStateOf<ScheduledTask?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    val isActiveTurn = chatRuntime.phase in setOf(
        ChatPhase.STREAMING,
        ChatPhase.TOOL_EXECUTING,
        ChatPhase.WAITING_APPROVAL,
    )
    val unreadCount = remember(inboxItems) { inboxItems.count { it.status == InboxItemStatus.UNREAD } }
    val pendingCount = remember(inboxItems) { inboxItems.count { it.status != InboxItemStatus.DONE } }
    val doneCount = remember(inboxItems) { inboxItems.count { it.status == InboxItemStatus.DONE } }
    val todayCount = remember(inboxItems) { inboxItems.count { AgentInboxCodec.isSameLocalDay(it.createdAtMillis) } }
    val enabledTaskCount = remember(tasks) { tasks.count { it.enabled } }
    val nextTask = remember(tasks) {
        tasks.filter { it.enabled && it.nextRunAtMillis > 0L }.minByOrNull { it.nextRunAtMillis }
    }
    val filteredInbox = remember(inboxItems, inboxFilter) {
        when (inboxFilter) {
            InboxFilter.PENDING -> inboxItems.filter { it.status != InboxItemStatus.DONE }
            InboxFilter.TODAY -> inboxItems.filter { AgentInboxCodec.isSameLocalDay(it.createdAtMillis) }
            InboxFilter.ALL -> inboxItems
        }
    }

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
        // Top Header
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
                        unreadCount > 0 -> "$unreadCount 条未读动态 · $enabledTaskCount 个定时助手运行中"
                        pendingCount > 0 -> "$pendingCount 项待处理 · $enabledTaskCount 个定时助手运行中"
                        enabledTaskCount > 0 -> "今日已清零 · $enabledTaskCount 个定时助手运行中"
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
                    .clickable { showCreateSheet = true }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            ) {
                PlusIcon(Color.White, 14.dp)
                Text("新建", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Clean 2-tab segmented switcher: 今日动态 | 定时助手
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceAlt)
                .padding(3.dp),
        ) {
            MissionTabPill(
                label = if (pendingCount > 0) "今日动态 ($pendingCount)" else "今日动态",
                selected = activeTab == MissionTab.INBOX,
                hasDot = unreadCount > 0,
                colors = colors,
                modifier = Modifier.weight(1f),
                onClick = { activeTab = MissionTab.INBOX },
            )
            MissionTabPill(
                label = if (enabledTaskCount > 0) "定时助手 ($enabledTaskCount)" else "定时助手",
                selected = activeTab == MissionTab.SCHEDULES,
                hasDot = false,
                colors = colors,
                modifier = Modifier.weight(1f),
                onClick = { activeTab = MissionTab.SCHEDULES },
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            // Live pending approval / active run card — always surfaced on top when active!
            val pendingApproval = chatRuntime.pendingApproval
            if (chatRuntime.phase == ChatPhase.WAITING_APPROVAL && pendingApproval != null) {
                item(key = "live-approval") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(6.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x18000000))
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.cardElevated)
                            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShieldIcon(colors.accent, 15.dp)
                            Text("待你审批的操作", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "${pendingApproval.tool} · ${pendingApproval.argumentsSummary.ifBlank { pendingApproval.target }}",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(
                                label = "拒绝",
                                bg = colors.surfaceAlt,
                                fg = colors.text,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch { runCatching { runtime.agent.decideApproval(pendingApproval.requestNonce, false) } }
                                },
                            )
                            PillButton(
                                label = "允许执行",
                                bg = colors.accent,
                                fg = Color.White,
                                modifier = Modifier.weight(1.2f),
                                onClick = {
                                    scope.launch { runCatching { runtime.agent.decideApproval(pendingApproval.requestNonce, true) } }
                                },
                            )
                        }
                    }
                }
            } else if (isActiveTurn) {
                item(key = "active-run") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.accentSoft)
                            .border(1.dp, colors.accent.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                            .clickable { chatRuntime.conversationId?.let(onOpenConversation) ?: onBack() }
                            .padding(14.dp),
                    ) {
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(colors.accent))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (chatRuntime.phase == ChatPhase.TOOL_EXECUTING) {
                                    "助手正在执行第 ${chatRuntime.activeTools.size + 1} 步…"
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
                                .clickable { scope.launch { runCatching { runtime.agent.cancelChatTurn() } } }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (activeTab == MissionTab.INBOX) {
                // Today's KPI overview strip
                item(key = "inbox-metrics") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MetricMiniCard("待处理", pendingCount.toString(), pendingCount > 0, colors, Modifier.weight(1f))
                        MetricMiniCard("今日产出", todayCount.toString(), false, colors, Modifier.weight(1f))
                        MetricMiniCard("定时助手", enabledTaskCount.toString(), false, colors, Modifier.weight(1f))
                    }
                }

                // Filter bar + Mark all read
                item(key = "inbox-filter") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        InboxFilter.entries.forEach { f ->
                            val selected = inboxFilter == f
                            Text(
                                text = f.label,
                                color = if (selected) colors.accent else colors.textSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                    .clickable { inboxFilter = f }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (unreadCount > 0) {
                            Text(
                                text = "全部已读",
                                color = colors.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable {
                                        scope.launch {
                                            runCatching { runtime.agent.markAllInboxRead() }
                                            toast = "已全部标为已读"
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        } else if (doneCount > 0 && inboxFilter != InboxFilter.PENDING) {
                            Text(
                                text = "清理已处理",
                                color = colors.muted,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable {
                                        scope.launch {
                                            runCatching { runtime.agent.clearDoneInboxItems() }
                                            toast = "已清理已处理动态"
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                // Upcoming next scheduled run preview strip
                if (nextTask != null) {
                    item(key = "next-schedule-preview") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.surfaceAlt)
                                .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                                .padding(horizontal = 13.dp, vertical = 11.dp),
                        ) {
                            ClockIcon(colors.accent, 16.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "下一场定时：${nextTask.title}",
                                    color = colors.text,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${ScheduledTaskClock.formatScheduleLabel(nextTask)} · 下次 ${ScheduledTaskClock.formatNextRunLabel(nextTask)}",
                                    color = colors.muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Text(
                                text = "立即运行",
                                color = if (isActiveTurn) colors.muted else colors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(colors.surface)
                                    .clickable(enabled = !isActiveTurn) {
                                        scope.launch {
                                            runCatching { runtime.agent.runScheduledTaskNow(nextTask.id, activity) }
                                                .onSuccess { convId -> onOpenConversation(convId) }
                                                .onFailure { toast = it.message ?: "启动失败" }
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                // Inbox Feed Items or Clean Catch-up Empty State
                if (filteredInbox.isEmpty()) {
                    item(key = "inbox-empty") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.surfaceAlt)
                                .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                .padding(18.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                InboxIcon(colors.accent, 18.dp)
                                Text(
                                    text = if (inboxFilter == InboxFilter.PENDING) "当前待办与简报已全部处理完" else "暂无动态记录",
                                    color = colors.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = "之后每一次定时早报推送、联网调研总结或生成的文件笔记，都会自动汇总到这里供你集中阅读、标记已处理与回溯。",
                                color = colors.textSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillButton(
                                    label = "去配置定时助手",
                                    bg = colors.accentSoft,
                                    fg = colors.accent,
                                    onClick = { activeTab = MissionTab.SCHEDULES },
                                )
                            }
                        }
                    }
                } else {
                    items(filteredInbox, key = { it.id }) { item ->
                        InboxFeedCard(
                            item = item,
                            colors = colors,
                            isSpeaking = speakingItemId == item.id,
                            onToggleSpeak = {
                                val text = "${item.title}。${item.summary}"
                                runtime.agent.toggleSpeak(item.id, text) { err -> toast = err }
                            },
                            onOpen = {
                                scope.launch {
                                    if (item.status == InboxItemStatus.UNREAD) {
                                        runCatching { runtime.agent.markInboxItemStatus(item.id, InboxItemStatus.READ) }
                                    }
                                }
                                item.conversationId?.let(onOpenConversation)
                            },
                            onToggleDone = {
                                val next = if (item.status == InboxItemStatus.DONE) InboxItemStatus.READ else InboxItemStatus.DONE
                                scope.launch {
                                    runCatching { runtime.agent.markInboxItemStatus(item.id, next) }
                                    toast = if (next == InboxItemStatus.DONE) "已标为已处理" else "已移回待处理"
                                }
                            },
                            onDelete = {
                                scope.launch {
                                    runCatching { runtime.agent.deleteInboxItem(item.id) }
                                    toast = "已移除该动态"
                                }
                            },
                        )
                    }
                }
            } else {
                // TAB 2: 定时助手 (Scheduled Automations + 1-Tap Templates)
                item(key = "section-mine") {
                    Text(
                        text = "我的定时助手 (${tasks.size})",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                if (tasks.isEmpty()) {
                    item(key = "empty-tasks") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.surfaceAlt)
                                .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                .padding(18.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ClockIcon(colors.accent, 18.dp)
                                Text("还没有定时任务", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = "点击下方模板一键开启，或在聊天里直接说「每天早 8 点帮我搜集 AI 行业新闻」，完成后会自动送到「今日动态」供你阅读。",
                                color = colors.textSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            )
                        }
                    }
                } else {
                    items(tasks, key = { it.id }) { task ->
                        ScheduledTaskCard(
                            task = task,
                            colors = colors,
                            busy = isActiveTurn,
                            onToggle = { enabled ->
                                scope.launch {
                                    runCatching { runtime.agent.toggleScheduledTask(task.id, enabled) }
                                        .onSuccess {
                                            toast = if (enabled) "已开启「${task.title}」" else "已暂停「${task.title}」"
                                        }
                                }
                            },
                            onRunNow = {
                                scope.launch {
                                    runCatching { runtime.agent.runScheduledTaskNow(task.id, activity) }
                                        .onSuccess { convId -> onOpenConversation(convId) }
                                        .onFailure { toast = it.message ?: "启动失败" }
                                }
                            },
                            onOpenResult = { convId -> onOpenConversation(convId) },
                            onEdit = { editingTask = task },
                            onDelete = { pendingDeleteTask = task },
                        )
                    }
                }

                item(key = "section-templates") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "一键启用常用定时助手",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                items(BUILTIN_TEMPLATES, key = { it.title }) { template ->
                    val alreadyExists = tasks.any { it.title == template.title }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(2.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x10000000))
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.cardElevated)
                            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                        ) {
                            if (template.kind == ScheduleKind.INTERVAL_HOURS) {
                                GlobeIcon(colors.accent, 18.dp)
                            } else {
                                ClockIcon(colors.accent, 18.dp)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(template.title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(template.subtitle, color = colors.muted, fontSize = 12.sp)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (alreadyExists) colors.surfaceAlt else colors.accentSoft)
                                .clickable(enabled = !alreadyExists) {
                                    scope.launch {
                                        runCatching {
                                            runtime.agent.createScheduledTask(
                                                title = template.title,
                                                prompt = template.prompt,
                                                scheduleKind = template.kind,
                                                hour = template.hour,
                                                minute = template.minute,
                                                intervalHours = template.intervalHours,
                                            )
                                        }.onSuccess { created ->
                                            val next = ScheduledTaskClock.formatNextRunLabel(created)
                                            toast = "已启用，下次执行：$next"
                                        }.onFailure {
                                            toast = it.message ?: "创建失败"
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = if (alreadyExists) "已添加" else "一键添加",
                                color = if (alreadyExists) colors.muted else colors.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                item(key = "hint-footer") {
                    Text(
                        text = "提示：定时任务通过 Android 原生系统闹钟唤醒并在后台自动运行联网搜索与只读能力，完成后推送通知并汇入「今日动态」。",
                        color = colors.muted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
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

    pendingDeleteTask?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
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
                TextButton(onClick = {
                    val id = target.id
                    val title = target.title
                    pendingDeleteTask = null
                    scope.launch {
                        runCatching { runtime.agent.deleteScheduledTask(id) }
                            .onSuccess { toast = "已删除「$title」" }
                    }
                }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    if (showCreateSheet || editingTask != null) {
        val currentEdit = editingTask
        CreateScheduledTaskSheet(
            colors = colors,
            initialTask = currentEdit,
            onDismiss = {
                showCreateSheet = false
                editingTask = null
            },
            onSave = { title, prompt, kind, hour, minute, intervalHours ->
                scope.launch {
                    if (currentEdit != null) {
                        runCatching {
                            runtime.agent.updateScheduledTask(
                                taskId = currentEdit.id,
                                title = title,
                                prompt = prompt,
                                scheduleKind = kind,
                                hour = hour,
                                minute = minute,
                                intervalHours = intervalHours,
                            )
                        }.onSuccess { updated ->
                            editingTask = null
                            toast = "已更新「${updated.title}」· 下次：${ScheduledTaskClock.formatNextRunLabel(updated)}"
                        }.onFailure {
                            toast = it.message ?: "更新失败"
                        }
                    } else {
                        runCatching {
                            runtime.agent.createScheduledTask(
                                title = title,
                                prompt = prompt,
                                scheduleKind = kind,
                                hour = hour,
                                minute = minute,
                                intervalHours = intervalHours,
                            )
                        }.onSuccess { created ->
                            showCreateSheet = false
                            activeTab = MissionTab.SCHEDULES
                            toast = "已创建，下次执行：${ScheduledTaskClock.formatNextRunLabel(created)}"
                        }.onFailure {
                            toast = it.message ?: "创建失败"
                        }
                    }
                }
            },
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

@Composable
private fun MetricMiniCard(
    label: String,
    value: String,
    highlight: Boolean,
    colors: PocketRunColors,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(if (highlight) colors.accentSoft else colors.surfaceAlt)
            .border(1.dp, if (highlight) colors.accent.copy(alpha = 0.22f) else colors.border, RoundedCornerShape(15.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
    ) {
        Text(
            text = value,
            color = if (highlight) colors.accent else colors.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            color = if (highlight) colors.accent else colors.muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun InboxFeedCard(
    item: AgentInboxItem,
    colors: PocketRunColors,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onOpen: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val isUnread = item.status == InboxItemStatus.UNREAD
    val isDone = item.status == InboxItemStatus.DONE
    val timeLabel = remember(item.createdAtMillis) { AgentInboxCodec.formatRelativeTime(item.createdAtMillis) }
    val isManualPin = item.kind == InboxItemKind.BRIEFING && item.taskId.isNullOrBlank()
    val kindLabel = when {
        isManualPin -> "收藏动态"
        item.kind == InboxItemKind.BRIEFING -> "定时简报"
        item.kind == InboxItemKind.RESEARCH -> if (item.sourceCount > 0) "联网调研 · ${item.sourceCount} 次检索" else "联网调研"
        item.kind == InboxItemKind.ARTIFACT -> "文件产出"
        else -> "执行提醒"
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (isDone) 1.dp else 3.dp, RoundedCornerShape(20.dp), ambientColor = Color(0x12000000))
            .clip(RoundedCornerShape(20.dp))
            .background(if (isDone) colors.surfaceAlt else colors.cardElevated)
            .border(
                width = 1.dp,
                color = if (isUnread) colors.accent.copy(alpha = 0.35f) else colors.border,
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(enabled = !item.conversationId.isNullOrBlank(), onClick = onOpen)
            .padding(15.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (item.kind == InboxItemKind.ALERT) colors.dangerSoft else colors.accentSoft),
            ) {
                when {
                    isManualPin -> SparkleIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.BRIEFING -> ClockIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.RESEARCH -> GlobeIcon(colors.accent, 15.dp)
                    item.kind == InboxItemKind.ARTIFACT -> FolderIcon(colors.accent, 15.dp)
                    else -> ShieldIcon(colors.danger, 15.dp)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isUnread) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.accent))
                    }
                    Text(
                        text = item.title,
                        color = if (isDone) colors.muted else colors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = "$kindLabel · $timeLabel",
                    color = colors.muted,
                    fontSize = 11.5.sp,
                )
            }
        }

        if (item.summary.isNotBlank()) {
            Text(
                text = item.summary,
                color = if (isDone) colors.muted else colors.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (!item.conversationId.isNullOrBlank()) {
                Text(
                    text = "阅读完整内容",
                    color = colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.accentSoft)
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isSpeaking) colors.accentSoft else colors.surfaceAlt)
                    .clickable(onClick = onToggleSpeak)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                if (isSpeaking) {
                    StopSquareIcon(colors.accent, 11.dp)
                    Text("停止", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    SpeakerIcon(colors.textSecondary, 12.dp)
                    Text("听一听", color = colors.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onToggleDone)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                CheckIcon(if (isDone) colors.online else colors.textSecondary, 12.dp)
                Text(
                    text = if (isDone) "已处理" else "完成",
                    color = if (isDone) colors.online else colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onDelete),
            ) {
                TrashIcon(colors.muted, 13.dp)
            }
        }
    }
}

@Composable
private fun ScheduledTaskCard(
    task: ScheduledTask,
    colors: PocketRunColors,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onOpenResult: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheduleText = remember(task) { ScheduledTaskClock.formatScheduleLabel(task) }
    val nextRunText = remember(task) { ScheduledTaskClock.formatNextRunLabel(task) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(3.dp, RoundedCornerShape(20.dp), ambientColor = Color(0x12000000))
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardElevated)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(15.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = task.title,
                    color = colors.text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = scheduleText,
                        color = if (task.enabled) colors.accent else colors.muted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (task.enabled) colors.accentSoft else colors.surfaceAlt)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    Text(
                        text = "下次：$nextRunText",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
            }
            Switch(
                checked = task.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.accent,
                    uncheckedThumbColor = colors.surface,
                    uncheckedTrackColor = colors.border,
                ),
            )
        }

        Text(
            text = task.prompt,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (task.lastSummary.isNotBlank()) {
            val statusColor = when (task.lastStatus) {
                "succeeded" -> colors.online
                "running" -> colors.accent
                "failed" -> colors.danger
                else -> colors.muted
            }
            val statusText = when (task.lastStatus) {
                "succeeded" -> "上次已完成"
                "running" -> "正在执行…"
                "failed" -> "上次未完成"
                else -> "待运行"
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .clickable(enabled = !task.lastConversationId.isNullOrBlank()) {
                        task.lastConversationId?.let(onOpenResult)
                    }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(statusText, color = statusColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    if (!task.lastConversationId.isNullOrBlank()) {
                        Text("查看简报 ›", color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text(
                    text = task.lastSummary,
                    color = colors.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (busy) colors.surfaceAlt else colors.accentSoft)
                    .clickable(enabled = !busy, onClick = onRunNow)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                PlayIcon(if (busy) colors.muted else colors.accent, 12.dp)
                Text(
                    text = if (task.lastStatus == "running") "执行中…" else "立即运行",
                    color = if (busy) colors.muted else colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (!task.lastConversationId.isNullOrBlank()) {
                Text(
                    text = "最近结果",
                    color = colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .clickable { onOpenResult(task.lastConversationId) }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .semantics { contentDescription = "编辑定时任务" }
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onEdit),
            ) {
                EditIcon(colors.muted, 14.dp)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .semantics { contentDescription = "删除定时任务" }
                    .clip(CircleShape)
                    .background(colors.surfaceAlt)
                    .clickable(onClick = onDelete),
            ) {
                TrashIcon(colors.muted, 14.dp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateScheduledTaskSheet(
    colors: PocketRunColors,
    initialTask: ScheduledTask? = null,
    onDismiss: () -> Unit,
    onSave: (title: String, prompt: String, kind: ScheduleKind, hour: Int, minute: Int, intervalHours: Int) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(initialTask?.id) { mutableStateOf(initialTask?.title.orEmpty()) }
    var prompt by remember(initialTask?.id) { mutableStateOf(initialTask?.prompt.orEmpty()) }
    var kind by remember(initialTask?.id) { mutableStateOf(initialTask?.scheduleKind ?: ScheduleKind.DAILY) }
    var hourText by remember(initialTask?.id) {
        mutableStateOf(String.format("%02d", initialTask?.hour ?: 8))
    }
    var minuteText by remember(initialTask?.id) {
        mutableStateOf(String.format("%02d", initialTask?.minute ?: 30))
    }
    var intervalHours by remember(initialTask?.id) { mutableIntStateOf(initialTask?.intervalHours ?: 4) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (initialTask != null) "编辑定时助手任务" else "新建定时助手任务",
                    color = colors.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            CompactTextInput(
                value = title,
                onValueChange = { title = it; error = null },
                placeholder = "任务名称，如：每日科技早报",
                colors = colors,
                bg = colors.surfaceAlt,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (prompt.isEmpty()) {
                    Text(
                        text = "到点后让 PocketRun 做什么？（例如：联网搜集今天最值得关注的 AI 新闻并总结成 3 条要点）",
                        color = colors.muted,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    )
                }
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it; error = null },
                    minLines = 3,
                    maxLines = 5,
                    textStyle = TextStyle(color = colors.text, fontSize = 14.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp),
            ) {
                listOf(
                    "每天" to ScheduleKind.DAILY,
                    "每 N 小时" to ScheduleKind.INTERVAL_HOURS,
                    "单次" to ScheduleKind.ONCE,
                ).forEach { (label, option) ->
                    val selected = kind == option
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.surface else Color.Transparent)
                            .clickable { kind = option }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.accent else colors.muted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            if (kind == ScheduleKind.INTERVAL_HOURS) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    listOf(1, 2, 4, 6, 12, 24).forEach { h ->
                        val selected = intervalHours == h
                        Text(
                            text = "每 ${h} 小时",
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                .clickable { intervalHours = h }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    listOf("08:00", "08:30", "12:00", "18:00", "21:30").forEach { preset ->
                        val parts = preset.split(":")
                        val selected = hourText.padStart(2, '0') == parts[0] && minuteText.padStart(2, '0') == parts[1]
                        Text(
                            text = preset,
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    hourText = parts[0]
                                    minuteText = parts[1]
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("触发时间", color = colors.muted, fontSize = 13.sp)
                    SmallNumberBox(
                        value = hourText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hourText = it },
                        placeholder = "08",
                        colors = colors,
                    )
                    Text(":", color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    SmallNumberBox(
                        value = minuteText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minuteText = it },
                        placeholder = "30",
                        colors = colors,
                    )
                    Text("（24 小时制）", color = colors.muted, fontSize = 12.sp)
                }
            }

            if (error != null) {
                Text(error!!, color = colors.danger, fontSize = 12.5.sp)
            }

            PillButton(
                label = if (initialTask != null) "保存修改" else "创建并启用定时任务",
                bg = colors.accent,
                fg = Color.White,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val cleanTitle = title.trim()
                    val cleanPrompt = prompt.trim()
                    if (cleanTitle.isEmpty()) {
                        error = "请填写任务名称。"
                        return@PillButton
                    }
                    if (cleanPrompt.isEmpty()) {
                        error = "请填写到点后要执行的指令内容。"
                        return@PillButton
                    }
                    val h = (hourText.toIntOrNull() ?: 8).coerceIn(0, 23)
                    val m = (minuteText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    onSave(cleanTitle, cleanPrompt, kind, h, m, intervalHours)
                },
            )
        }
    }
}

@Composable
private fun SmallNumberBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceAlt)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(vertical = 8.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = colors.muted, fontSize = 14.5.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}
