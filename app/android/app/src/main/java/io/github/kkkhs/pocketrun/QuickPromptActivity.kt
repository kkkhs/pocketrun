package io.github.kkkhs.pocketrun

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import io.github.kkkhs.pocketrun.taskhost.ChatPhase
import io.github.kkkhs.pocketrun.ui.ArrowUpIcon
import io.github.kkkhs.pocketrun.ui.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.CloseIcon
import io.github.kkkhs.pocketrun.ui.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.PillButton
import io.github.kkkhs.pocketrun.ui.PocketRunBrandMark
import io.github.kkkhs.pocketrun.ui.PocketRunTheme
import io.github.kkkhs.pocketrun.ui.ShieldIcon
import io.github.kkkhs.pocketrun.ui.StopSquareIcon
import io.github.kkkhs.pocketrun.ui.StreamingMarkdownView
import io.github.kkkhs.pocketrun.ui.formatByteSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Floating translucent quick-ask popup Activity that hovers over any foreground app.
 * Triggered by:
 * - System Quick Settings Tile (控制中心快捷磁贴)
 * - Home Screen 4x1 Widget
 * - Launcher long-press Shortcut (快速提问)
 * - Android Share Sheet (ACTION_SEND text/plain from WeChat / Browser / Notes)
 */
class QuickPromptActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val runtime = (application as MainApplication).runtime
        val sharedText = extractSharedText(intent)
        val sharedImageUri = extractSharedImageUri(intent)
        setContent {
            QuickPromptOverlay(
                runtime = runtime,
                activity = this,
                initialText = sharedText,
                initialImageUri = sharedImageUri,
                onDismiss = { finish() },
                onExpandFullApp = {
                    startActivity(
                        Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        },
                    )
                    finish()
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        isInForeground = true
    }

    override fun onPause() {
        isInForeground = false
        super.onPause()
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
                if (text.isNotEmpty()) "请帮我处理这段内容：\n$text" else ""
            }
            else -> intent.getStringExtra(EXTRA_PREFILL).orEmpty()
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty()
        if (!type.startsWith("image/")) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
    }

    companion object {
        const val EXTRA_PREFILL = "quick_prefill"
        @Volatile
        var isInForeground: Boolean = false
            private set
    }
}

@Composable
private fun QuickPromptOverlay(
    runtime: PocketRunRuntime,
    activity: ComponentActivity,
    initialText: String,
    initialImageUri: Uri?,
    onDismiss: () -> Unit,
    onExpandFullApp: () -> Unit,
) {
    val themePref by runtime.agent.themePreference.collectAsState()
    val bootstrapped by runtime.agent.bootstrapped.collectAsState()
    val chatRuntime by runtime.agent.chatRuntime.collectAsState()
    val readiness by runtime.agent.readiness.collectAsState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var draft by remember { mutableStateOf(initialText) }
    var attachedImage by remember { mutableStateOf<ChatImageAttachment?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var sentInThisPopup by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (!bootstrapped) runtime.agent.bootstrap()
        if (initialImageUri != null) {
            runCatching { runtime.agent.importImageAttachment(initialImageUri) }
                .onSuccess { attachedImage = it }
                .onFailure { error = it.message ?: "无法读取分享的图片。" }
        }
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    val isActive = chatRuntime.phase in setOf(
        ChatPhase.STREAMING,
        ChatPhase.TOOL_EXECUTING,
        ChatPhase.WAITING_APPROVAL,
    )

    PocketRunTheme(preference = themePref) {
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
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PocketRunBrandMark(size = 28.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("PocketRun 快捷助手", color = colors.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (readiness.displayReady) "手机分身已就绪 · 可后台操控应用" else "发完即可切回原应用，任务栏看进度",
                            color = if (readiness.displayReady) colors.online else colors.muted,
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

                // Live response / approval inside floating popup
                if (sentInThisPopup || isActive) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (isActive) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = when (chatRuntime.phase) {
                                        ChatPhase.WAITING_APPROVAL -> "等待确认操作"
                                        ChatPhase.TOOL_EXECUTING -> "正在执行第 ${chatRuntime.activeTools.size + 1} 步…"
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

                        val pending = chatRuntime.pendingApproval
                        if (chatRuntime.phase == ChatPhase.WAITING_APPROVAL && pending != null) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceAlt)
                                    .padding(12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ShieldIcon(colors.accent, 14.dp)
                                    Text("确认执行：${pending.tool}", color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Text(pending.argumentsSummary.ifBlank { pending.target }, color = colors.muted, fontSize = 12.5.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillButton(
                                        label = "拒绝",
                                        bg = colors.surface,
                                        fg = colors.text,
                                        modifier = Modifier.weight(1f),
                                        onClick = { scope.launch { runCatching { runtime.agent.decideApproval(pending.requestNonce, false) } } },
                                    )
                                    PillButton(
                                        label = "允许",
                                        bg = colors.accent,
                                        fg = Color.White,
                                        modifier = Modifier.weight(1.2f),
                                        onClick = { scope.launch { runCatching { runtime.agent.decideApproval(pending.requestNonce, true) } } },
                                    )
                                }
                            }
                        }

                        if (chatRuntime.streamingText.isNotEmpty()) {
                            StreamingMarkdownView(
                                text = chatRuntime.streamingText,
                                streaming = chatRuntime.phase == ChatPhase.STREAMING,
                                onCopyCode = { runtime.agent.copyToClipboard(it) },
                            )
                        }
                    }
                }

                if (error != null) {
                    Text(error!!, color = colors.danger, fontSize = 12.5.sp)
                }

                val currentPhoto = attachedImage
                if (currentPhoto != null) {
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
                                .clickable { attachedImage = null },
                        ) {
                            CloseIcon(colors.muted, 10.dp)
                        }
                    }
                }

                // Compact input pill with sculpted border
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
                        if (draft.isEmpty()) {
                            Text(
                                text = if (attachedImage != null) "问问关于这张图的问题，或直接发送…" else "直接吩咐一句，或粘贴一段文字…",
                                color = colors.muted,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            maxLines = 4,
                            textStyle = TextStyle(color = colors.text, fontSize = 15.sp, lineHeight = 21.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    if (isActive) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.dangerSoft)
                                .clickable { scope.launch { runCatching { runtime.agent.cancelChatTurn() } } },
                        ) {
                            StopSquareIcon(colors.danger, 13.dp)
                        }
                    } else {
                        val canSend = draft.isNotBlank() || attachedImage != null
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (canSend) colors.accent else colors.border)
                                .clickable(enabled = canSend) {
                                    val clean = draft.trim()
                                    val img = attachedImage
                                    if (clean.isEmpty() && img == null) return@clickable
                                    draft = ""
                                    attachedImage = null
                                    error = null
                                    sentInThisPopup = true
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    scope.launch {
                                        runCatching {
                                            runtime.agent.createNewConversation()
                                            runtime.agent.sendChatMessage(
                                                prompt = clean,
                                                includeMemory = true,
                                                activity = activity,
                                                image = img,
                                            )
                                        }.onFailure {
                                            error = it.message ?: "发送失败。"
                                            draft = clean
                                            attachedImage = img
                                        }
                                    }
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
