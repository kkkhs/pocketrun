package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemorySheet(
    viewModelFactory: ViewModelProvider.Factory,
    onDismiss: () -> Unit,
) {
    val viewModel: MemoryViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val handleDismiss = {
        viewModel.resetTransientState()
        onDismiss()
    }

    MemorySheetContent(
        state = state,
        onDismiss = handleDismiss,
        onDraftChange = viewModel::onDraftNoteChanged,
        onSaveNote = viewModel::onSaveNote,
        onDeleteNote = viewModel::onDeleteNote,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemorySheetContent(
    state: MemoryUiState,
    onDismiss: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNote: (String) -> Unit,
) {
    val colors = LocalPocketColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("我的偏好记忆", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "已存 ${state.snapshot.notes.size}/8 条 · 对话时自动参考，随时可删改",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (state.error != null) Text(state.error, color = colors.danger, fontSize = 12.5.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactTextInput(
                    value = state.draftNote,
                    onValueChange = onDraftChange,
                    placeholder = "例如：回复尽量简短、优先使用中文表格…",
                    colors = colors,
                    bg = colors.surfaceAlt,
                    modifier = Modifier.weight(1f),
                )
                PillButton(
                    label = "添加",
                    bg = colors.accentSoft,
                    fg = colors.accent,
                    enabled = !state.busy && state.draftNote.isNotBlank(),
                    onClick = onSaveNote,
                )
            }

            if (state.snapshot.notes.isEmpty()) {
                Text(
                    text = "暂无记忆笔记。对话中提到你的称呼、兴趣或回复风格时，PocketRun 会自动记住，也可以在这里手动添加。",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.snapshot.notes.forEach { note ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceAlt)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = note.text,
                                color = colors.text,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !state.busy) { onDeleteNote(note.id) }
                                    .padding(6.dp),
                            ) {
                                TrashIcon(colors.muted, 15.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
