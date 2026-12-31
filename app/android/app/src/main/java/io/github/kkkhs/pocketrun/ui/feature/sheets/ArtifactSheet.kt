package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.components.MarkdownView
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle
import io.github.kkkhs.pocketrun.ui.components.formatByteSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtifactSheet(
    viewModelFactory: ViewModelProvider.Factory,
    filePath: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
) {
    val viewModel: ArtifactViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, filePath) {
        viewModel.openFile(filePath)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                ArtifactEffect.Copied -> onCopied()
            }
        }
    }

    val handleDismiss = {
        viewModel.resetSession()
        onDismiss()
    }

    ArtifactSheetContent(
        state = state.copy(filePath = state.filePath.ifBlank { filePath }),
        onDismiss = handleDismiss,
        onEditModeChange = viewModel::onEditModeChanged,
        onContentChange = viewModel::onContentChanged,
        onCopyCode = viewModel::onCopyCode,
        onCopyAll = viewModel::onCopyAll,
        onShare = { viewModel.onShare() },
        onSave = viewModel::onSave,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtifactSheetContent(
    state: ArtifactUiState,
    onDismiss: () -> Unit,
    onEditModeChange: (Boolean) -> Unit,
    onContentChange: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onCopyAll: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.filePath,
                        color = colors.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "我的文件 · ${formatByteSize(state.bytes.toLong())}",
                        color = colors.muted,
                        fontSize = 12.5.sp,
                    )
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            // Segmented mode toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp),
            ) {
                listOf("阅读视图" to false, "编辑内容" to true).forEach { (label, isEdit) ->
                    val selected = state.editMode == isEdit
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.surface else Color.Transparent)
                            .clickable { onEditModeChange(isEdit) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.text else colors.muted,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            if (state.error != null) Text(state.error, color = colors.danger, fontSize = 13.sp)
            if (state.notice != null) Text(state.notice, color = colors.accent, fontSize = 13.sp)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    state.loading -> CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    !state.editMode -> MarkdownView(
                        text = state.content,
                        onCopyCode = onCopyCode,
                    )
                    else -> BasicTextField(
                        value = state.content,
                        onValueChange = onContentChange,
                        textStyle = TextStyle(
                            color = colors.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceAlt)
                            .padding(14.dp)
                            .testTag("artifact_editor_input"),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    label = "复制全文",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = onCopyAll,
                )
                PillButton(
                    label = "分享",
                    bg = colors.surfaceAlt,
                    fg = colors.text,
                    onClick = onShare,
                )
                if (state.editMode) {
                    PillButton(
                        label = if (state.saving) "保存中…" else "保存",
                        bg = colors.accentSoft,
                        fg = colors.accent,
                        enabled = !state.saving,
                        onClick = onSave,
                    )
                }
            }
        }
    }
}
