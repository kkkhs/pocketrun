package io.github.kkkhs.pocketrun.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.PocketRunController
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.formatByteSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun WorkspaceFilesScreen(
    runtime: PocketRunRuntime,
    onBack: () -> Unit,
    onOpenFile: (String) -> Unit,
    onAskInChat: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val files by runtime.agent.workspaceFiles.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showNewNoteDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("") }
    var newFileBody by remember { mutableStateOf("") }
    var pendingDeletePath by remember { mutableStateOf<String?>(null) }

    val docImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            runCatching { runtime.agent.importTextDocument(uri) }
                .onSuccess { imported ->
                    notice = "已导入 ${imported.path}（${formatByteSize(imported.bytes.toLong())}）"
                }
                .onFailure { error = it.message ?: "导入文件失败。" }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { runtime.agent.refreshWorkspaceFiles() }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2200)
            notice = null
        }
    }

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
                Text("本机私有笔记与文档 · ${files.size} 个文件", color = colors.muted, fontSize = 12.5.sp)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .clickable { scope.launch { runCatching { runtime.agent.refreshWorkspaceFiles() } } },
            ) {
                RefreshIcon(colors.text, 15.dp)
            }
        }

        // Quick action row: Create new note + Import local text document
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
                    .clickable {
                        newFileName = ""
                        newFileBody = ""
                        showNewNoteDialog = true
                    }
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
                    .clickable {
                        runCatching {
                            docImporter.launch(arrayOf("text/*", "application/json", "application/xml"))
                        }.onFailure { error = "无法打开系统文件选择器：${it.message}" }
                    }
                    .padding(vertical = 10.dp),
            ) {
                FolderIcon(colors.textSecondary, 15.dp)
                Spacer(Modifier.width(6.dp))
                Text("导入文本文档", color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (error != null) {
            Text(
                text = error!!,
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
            if (files.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surface)
                        .padding(vertical = 36.dp, horizontal = 20.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    files.forEachIndexed { idx, file ->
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
                                    .clickable { onAskInChat("请帮我阅读并分析我的文件 ${file.path}，提炼重点。") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text("对话处理", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .semantics { contentDescription = "删除文件 ${file.path}" }
                                    .clip(CircleShape)
                                    .clickable { pendingDeletePath = file.path }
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

        // Floating toast overlay (zero layout shift!)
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

    if (showNewNoteDialog) {
        AlertDialog(
            onDismissRequest = { showNewNoteDialog = false },
            containerColor = colors.surface,
            title = { Text("新建笔记", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CompactTextInput(
                        value = newFileName,
                        onValueChange = { newFileName = it.take(48) },
                        placeholder = "文件名，如 购物清单.md",
                        colors = colors,
                        bg = colors.surfaceAlt,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 100.dp, max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceAlt)
                            .padding(12.dp),
                    ) {
                        if (newFileBody.isEmpty()) {
                            Text("输入笔记内容…", color = colors.muted, fontSize = 14.sp)
                        }
                        BasicTextField(
                            value = newFileBody,
                            onValueChange = { newFileBody = it },
                            textStyle = TextStyle(color = colors.text, fontSize = 14.sp, lineHeight = 20.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val fileName = PocketRunController.sanitizeWorkspaceFileName(newFileName, fallbackPrefix = "note")
                    val body = newFileBody.ifBlank { "# $fileName\n" }
                    showNewNoteDialog = false
                    scope.launch {
                        error = null
                        runCatching { runtime.agent.writeWorkspaceFile(fileName, body) }
                            .onSuccess { notice = "已新建 ${it.path}" }
                            .onFailure { error = it.message ?: "新建笔记失败。" }
                    }
                }) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewNoteDialog = false }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }

    pendingDeletePath?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePath = null },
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
                TextButton(onClick = {
                    pendingDeletePath = null
                    scope.launch {
                        runCatching { runtime.agent.deleteWorkspaceFile(target) }
                            .onSuccess { notice = "已删除 $target" }
                            .onFailure { error = it.message }
                    }
                }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePath = null }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }
}
