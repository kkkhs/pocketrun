package io.github.kkkhs.pocketrun.ui.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.theme.BackArrowIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors

@Composable
internal fun SettingsRoute(
    viewModelFactory: ViewModelProvider.Factory,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenLiveScreen: () -> Unit = {},
) {
    val viewModel: SettingsViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsScreenContent(
        state = state,
        onBack = onBack,
        onOpenDiagnostics = onOpenDiagnostics,
        onOpenWireless = onOpenWireless,
        onOpenLiveScreen = onOpenLiveScreen,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onAction: (SettingsAction) -> Unit,
) {
    val colors = LocalPocketColors.current
    val pageBg = if (colors.dark) colors.background else Color(0xFFF7F9FC)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding()
            .imePadding()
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
            Text("设置与模型", color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ModelSettingsSection(
                state = state,
                colors = colors,
                onAction = onAction,
            )
            ControlSettingsSection(
                state = state,
                colors = colors,
                onOpenLiveScreen = onOpenLiveScreen,
                onOpenWireless = onOpenWireless,
                onOpenDiagnostics = onOpenDiagnostics,
                onAction = onAction,
            )
        }
    }

    state.pendingDeleteProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.CancelDeleteProfile) },
            containerColor = colors.surface,
            title = { Text("删除模型配置？", color = colors.text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "将从本机安全移除「${target.name.ifBlank { target.settings.model }}」及其加密密钥。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { onAction(SettingsAction.ConfirmDeleteProfile) }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(SettingsAction.CancelDeleteProfile) }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }
}
