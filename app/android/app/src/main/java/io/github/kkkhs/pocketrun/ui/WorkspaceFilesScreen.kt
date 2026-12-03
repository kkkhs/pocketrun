package io.github.kkkhs.pocketrun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.PocketRunRuntime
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

    LaunchedEffect(Unit) {
        runCatching { runtime.agent.refreshWorkspaceFiles() }
    }

    val pageBg = if (colors.dark) colors.background else Color(0xFFF7F9FC)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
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
                Text("私有工作区 · ${files.size} 个文件", color = colors.muted, fontSize = 12.5.sp)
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

        if (error != null) {
            Text(error!!, color = colors.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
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
                        Text("私有工作区暂无文件", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("可以在对话里让 AI 帮你生成笔记、表格或代码报告。", color = colors.muted, fontSize = 13.sp)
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
                                    .clickable { onAskInChat("请帮我阅读并分析工作区文件 ${file.path}") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text("对话处理", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        scope.launch {
                                            runCatching { runtime.agent.deleteWorkspaceFile(file.path) }
                                                .onFailure { error = it.message }
                                        }
                                    }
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
}
