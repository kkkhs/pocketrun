package io.github.kkkhs.pocketrun.ui.feature.files

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.formatByteSize
import io.github.kkkhs.pocketrun.ui.theme.BackArrowIcon
import io.github.kkkhs.pocketrun.ui.theme.FolderIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PlusIcon
import io.github.kkkhs.pocketrun.ui.theme.RefreshIcon
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon
import kotlinx.coroutines.delay

@Composable
internal fun WorkspaceFilesRoute(
    viewModelFactory: ViewModelProvider.Factory,
    onBack: () -> Unit,
    onOpenFile: (String) -> Unit,
    onAskInChat: (String) -> Unit,
) {
    val viewModel: WorkspaceFilesViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeNonce by remember { mutableIntStateOf(0) }

    val docImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.onAction(WorkspaceFilesAction.ImportDocumentUri(uri.toString()))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.onAction(WorkspaceFilesAction.Refresh)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is WorkspaceFilesEffect.ShowNotice -> {
                    notice = effect.message
                    noticeNonce++
                }
                WorkspaceFilesEffect.LaunchDocumentImporter -> {
                    runCatching {
                        docImporter.launch(arrayOf("text/*", "application/json", "application/xml"))
                    }.onFailure {
                        viewModel.onAction(WorkspaceFilesAction.ReportError("无法打开系统文件选择器：${it.message}"))
                    }
                }
            }
        }
    }

    LaunchedEffect(noticeNonce) {
        if (notice != null) {
            delay(2200)
            notice = null
        }
    }

    WorkspaceFilesScreenContent(
        state = state,
        notice = notice,
        onBack = onBack,
        onOpenFile = onOpenFile,
        onAskInChat = onAskInChat,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun WorkspaceFilesScreenContent(
    state: WorkspaceFilesUiState,
    notice: String?,
    onBack: () -> Unit,
    onOpenFile: (String) -> Unit,
    onAskInChat: (String) -> Unit,
    onAction: (WorkspaceFilesAction) -> Unit,
) {
    val colors = LocalPocketColors.current
    val pageBg = if (colors.dark) colors.background else Color(0xFFF7F9FC)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .clickable(onClick = onBack),
                ) {
                    BackArrowIcon(colors.text, 16.dp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("我的文件", color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("本机私有笔记与文档 · ${state.files.size} 个文件", color = colors.muted, fontSize = 12.5.sp)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .clickable { onAction(WorkspaceFilesAction.Refresh) },
                ) {
                    RefreshIcon(colors.text, 15.dp)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentSoft)
                        .clickable { onAction(WorkspaceFilesAction.OpenNewNoteDialog) }
                        .padding(vertical = 10.dp),
                ) {
                    PlusIcon(colors.accent, 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("新建笔记", color = colors.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface)
                        .border(0.8.dp, colors.border, RoundedCornerShape(14.dp))
                        .clickable { onAction(WorkspaceFilesAction.RequestImportDocument) }
                        .padding(vertical = 10.dp),
                ) {
                    FolderIcon(colors.textSecondary, 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("导入文本文档", color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            if (state.error != null) {
                Text(
                    text = state.error,
                    color = colors.danger,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (state.files.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surface)
                            .padding(vertical = 36.dp, horizontal = 20.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FolderIcon(colors.muted, 26.dp)
                            Text("还没有保存的文件", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = "可以点上方「新建笔记」或「导入文本文档」，也可以在对话里让 AI 帮你整理保存。",
                                color = colors.muted,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surface)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        state.files.forEachIndexed { idx, file ->
                            if (idx > 0) HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenFile(file.path) }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FolderIcon(colors.accent, 18.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.path, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                    Text(formatByteSize(file.bytes), color = colors.muted, fontSize = 12.sp)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(colors.accentSoft)
                                        .clickable {
                                            onAskInChat("请帮我阅读并分析我的文件 ${file.path}，提炼重点。")
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text("对话处理", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .semantics { contentDescription = "删除文件 ${file.path}" }
                                        .clip(CircleShape)
                                        .clickable { onAction(WorkspaceFilesAction.RequestDeleteFile(file.path)) }
                                        .padding(6.dp),
                                ) {
                                    TrashIcon(colors.muted, 15.dp)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        AnimatedVisibility(
            visible = notice != null,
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
                Text(notice.orEmpty(), color = colors.background, fontSize = 12.5.sp)
            }
        }
    }

    if (state.showNewNoteDialog) {
        AlertDialog(
            onDismissRequest = { onAction(WorkspaceFilesAction.DismissNewNoteDialog) },
            containerColor = colors.surface,
            title = { Text("新建笔记", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CompactTextInput(
                        value = state.newFileName,
                        onValueChange = { onAction(WorkspaceFilesAction.UpdateNewFileName(it)) },
                        placeholder = "文件名，如 购物清单.md",
                        colors = colors,
                        bg = colors.surfaceAlt,
                        inputTestTag = "new_note_name_input",
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 100.dp, max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceAlt)
                            .padding(12.dp),
                    ) {
                        if (state.newFileBody.isEmpty()) {
                            Text("输入笔记内容…", color = colors.muted, fontSize = 14.sp)
                        }
                        BasicTextField(
                            value = state.newFileBody,
                            onValueChange = { onAction(WorkspaceFilesAction.UpdateNewFileBody(it)) },
                            textStyle = TextStyle(color = colors.text, fontSize = 14.sp, lineHeight = 20.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_note_body_input"),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(WorkspaceFilesAction.SaveNewNote) }) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(WorkspaceFilesAction.DismissNewNoteDialog) }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    state.pendingDeletePath?.let { target ->
        AlertDialog(
            onDismissRequest = { onAction(WorkspaceFilesAction.CancelDeleteFile) },
            containerColor = colors.surface,
            title = { Text("删除这个文件？", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "「$target」删除后无法恢复。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { onAction(WorkspaceFilesAction.ConfirmDeleteFile) }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(WorkspaceFilesAction.CancelDeleteFile) }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }
}
