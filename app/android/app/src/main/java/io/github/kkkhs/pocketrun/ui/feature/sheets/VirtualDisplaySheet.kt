package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.theme.BackArrowIcon
import io.github.kkkhs.pocketrun.ui.theme.HomeIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.RefreshIcon
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.DockActionChip
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle
import kotlinx.coroutines.launch

/**
 * Zero-disk-roundtrip live Virtual Display Bottom Sheet.
 * Streams RAM Bitmaps directly from [VirtualDisplayViewModel] with SHA-256 frame deduplication
 * (zero flicker, zero temp file writes) and supports direct 1:1 touch/swipe/text injection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VirtualDisplaySheet(
    viewModelFactory: ViewModelProvider.Factory,
    displayId: Int,
    agentActive: Boolean,
    onStopAgent: () -> Unit,
    onDismiss: () -> Unit,
    onReleased: () -> Unit,
) {
    val viewModel: VirtualDisplayViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, displayId, agentActive) {
        viewModel.bindDisplay(displayId, agentActive)
    }

    DisposableEffect(viewModel, displayId) {
        onDispose {
            viewModel.stopStreaming()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                VirtualDisplayEffect.Released -> {
                    viewModel.resetSession()
                    onReleased()
                    onDismiss()
                }
            }
        }
    }

    val handleDismiss = {
        viewModel.resetSession()
        onDismiss()
    }

    VirtualDisplaySheetContent(
        state = state,
        displayId = displayId,
        agentActive = agentActive,
        onStopAgent = onStopAgent,
        onDismiss = handleDismiss,
        onTap = { x, y, size -> viewModel.onTap(displayId, x, y, size.width, size.height) },
        onSwipe = { start, end, size, elapsed ->
            viewModel.onSwipe(displayId, start.x, start.y, end.x, end.y, size.width, size.height, elapsed)
        },
        onTextChange = viewModel::onTextChanged,
        onSendText = { viewModel.onSendText(displayId) },
        onKeyPress = { key -> viewModel.onKeyPress(displayId, key) },
        onToggleInput = viewModel::onToggleInput,
        onRefresh = { viewModel.onManualRefresh(displayId) },
        onRelease = viewModel::onReleaseDisplay,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VirtualDisplaySheetContent(
    state: VirtualDisplayUiState,
    displayId: Int,
    agentActive: Boolean,
    onStopAgent: () -> Unit,
    onDismiss: () -> Unit,
    onTap: (x: Float, y: Float, boxSize: IntSize) -> Unit,
    onSwipe: (start: Offset, end: Offset, boxSize: IntSize, elapsedMs: Long) -> Unit,
    onTextChange: (String) -> Unit,
    onSendText: () -> Unit,
    onKeyPress: (String) -> Unit,
    onToggleInput: () -> Unit,
    onRefresh: () -> Unit,
    onRelease: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var frameBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var ripplePoint by remember { mutableStateOf<Offset?>(null) }
    val rippleProgress = remember { Animatable(0f) }

    fun showRipple(point: Offset) {
        ripplePoint = point
        scope.launch {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, animationSpec = tween(360))
            ripplePoint = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors.online))
                        Text("后台手机分身", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.onlineSoft)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("零落盘实时画面", color = colors.online, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "直接点击或滑动画面即可手动接管，不打扰主屏",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                    )
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (agentActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("AI 正在此分身执行任务", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "暂停 AI",
                        color = colors.danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onStopAgent)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (state.error != null) {
                Text(state.error, color = colors.danger, fontSize = 12.5.sp)
            }

            // Interactive 720x1280 live screen canvas
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (state.inputOpen) 260.dp else 520.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .aspectRatio(720f / 1280f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF0E1422))
                        .onSizeChanged { frameBoxSize = it }
                        .pointerInput(displayId, frameBoxSize) {
                            detectTapGestures { offset ->
                                if (frameBoxSize.width <= 0 || frameBoxSize.height <= 0) return@detectTapGestures
                                showRipple(offset)
                                onTap(offset.x, offset.y, frameBoxSize)
                            }
                        }
                        .pointerInput(displayId, frameBoxSize) {
                            var startPos = Offset.Zero
                            var endPos = Offset.Zero
                            var startTime = 0L
                            detectDragGestures(
                                onDragStart = { offset ->
                                    startPos = offset
                                    endPos = offset
                                    startTime = System.currentTimeMillis()
                                },
                                onDrag = { change, _ ->
                                    endPos = change.position
                                },
                                onDragEnd = {
                                    if (frameBoxSize.width <= 0 || frameBoxSize.height <= 0) return@detectDragGestures
                                    val elapsed = System.currentTimeMillis() - startTime
                                    onSwipe(startPos, endPos, frameBoxSize, elapsed)
                                },
                            )
                        },
                ) {
                    val bitmap = state.liveFrame?.bitmap
                    if (bitmap != null && !bitmap.isRecycled) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "手机分身实时画面",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CircularProgressIndicator(color = Color(0xFF60A5FA), strokeWidth = 2.5.dp)
                    }
                    val rp = ripplePoint
                    if (rp != null) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val p = rippleProgress.value
                            drawCircle(
                                color = Color(0xFF60A5FA).copy(alpha = (1f - p) * 0.7f),
                                radius = 14f + p * 44f,
                                center = rp,
                                style = Stroke(width = 4f),
                            )
                        }
                    }
                }
            }

            if (state.inputOpen) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactTextInput(
                        value = state.textToSend,
                        onValueChange = onTextChange,
                        placeholder = "输入要发送到分身的文字…",
                        colors = colors,
                        bg = colors.surfaceAlt,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        label = "发送",
                        bg = colors.accent,
                        fg = Color.White,
                        enabled = !state.busy && state.textToSend.isNotBlank(),
                        onClick = onSendText,
                    )
                }
            }

            // Bottom quick control dock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DockActionChip(
                    label = "返回",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { BackArrowIcon(colors.text, 14.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { onKeyPress("BACK") },
                )
                DockActionChip(
                    label = "主页",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { HomeIcon(colors.text, 14.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = { onKeyPress("HOME") },
                )
                DockActionChip(
                    label = "输入",
                    bg = if (state.inputOpen) colors.accentSoft else colors.surfaceAlt,
                    fg = if (state.inputOpen) colors.accent else colors.text,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleInput,
                )
                DockActionChip(
                    label = "刷新",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    icon = { RefreshIcon(colors.text, 13.dp) },
                    modifier = Modifier.weight(1f),
                    onClick = onRefresh,
                )
                DockActionChip(
                    label = "关闭",
                    bg = colors.dangerSoft,
                    fg = colors.danger,
                    modifier = Modifier.weight(0.95f),
                    onClick = onRelease,
                )
            }
        }
    }
}
