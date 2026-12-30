package io.github.kkkhs.pocketrun.ui.feature.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
import io.github.kkkhs.pocketrun.ui.theme.CheckIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle
import io.github.kkkhs.pocketrun.ui.components.consumerProfileSubtitle

@Immutable
internal data class ModelQuickSwitcherUiState(
    val profiles: List<ModelProfileSummary> = emptyList(),
    val developerMode: Boolean = false,
    val switching: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelQuickSwitcherSheet(
    state: ModelQuickSwitcherUiState,
    onSelectProfile: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("切换模型", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            if (state.profiles.isEmpty()) {
                Text("尚未保存模型配置，请前往「设置与模型」添加。", color = colors.muted, fontSize = 13.5.sp)
            } else {
                state.profiles.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (profile.active) colors.accentSoft else colors.surfaceAlt)
                            .clickable(enabled = !state.switching) { onSelectProfile(profile.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name.ifBlank { profile.settings.model },
                                color = if (profile.active) colors.accent else colors.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (state.developerMode) {
                                    "${profile.settings.model} · ${profile.settings.protocol.wireName.uppercase()}"
                                } else {
                                    consumerProfileSubtitle(profile.settings.model)
                                },
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                        }
                        if (profile.active) {
                            CheckIcon(colors.accent, 16.dp)
                        }
                    }
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .clickable {
                        onDismiss()
                        onOpenSettings()
                    }
                    .padding(vertical = 12.dp),
            ) {
                Text("管理全部模型与 API Key ›", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
