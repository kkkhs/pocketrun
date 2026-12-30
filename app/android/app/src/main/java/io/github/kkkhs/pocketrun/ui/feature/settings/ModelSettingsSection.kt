package io.github.kkkhs.pocketrun.ui.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.TrashIcon

@Composable
internal fun ModelSettingsSection(
    state: SettingsUiState,
    colors: PocketRunColors,
    onAction: (SettingsAction) -> Unit,
) {
    if (state.profiles.isNotEmpty()) {
        SettingsGroupCard(title = "已加密保存的模型配置", colors = colors) {
            state.profiles.forEachIndexed { idx, item ->
                if (idx > 0) HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.busy) {
                            onAction(SettingsAction.ActivateProfile(item))
                        }
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (item.active) colors.online else colors.border),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name.ifBlank { item.settings.model },
                            color = colors.text,
                            fontSize = 14.5.sp,
                            fontWeight = if (item.active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Text(
                            text = if (state.developerMode) {
                                "${item.settings.model} · ${item.settings.protocol.wireName.uppercase()}"
                            } else {
                                settingsProfileHint(item.settings.model)
                            },
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    if (item.active) {
                        Text("当前", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !state.busy) {
                                onAction(SettingsAction.RequestDeleteProfile(item))
                            }
                            .padding(6.dp),
                    ) {
                        TrashIcon(colors.muted, 14.dp)
                    }
                }
            }
        }
    }

    SettingsGroupCard(title = "添加或更新模型（Android Keystore 加密）", colors = colors) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BUILTIN_MODEL_PRESETS.forEach { preset ->
                val selected = state.model == preset.model && state.protocol == preset.protocol
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                        .clickable { onAction(SettingsAction.SelectPreset(preset)) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = preset.name,
                        color = if (selected) colors.accent else colors.text,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceAlt)
                .padding(3.dp),
        ) {
            listOf("OpenAI 兼容" to "openai", "Anthropic" to "anthropic").forEach { (label, wire) ->
                val selected = state.protocol == wire
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) colors.surface else Color.Transparent)
                        .clickable { onAction(SettingsAction.UpdateProtocol(wire)) }
                        .padding(vertical = 8.dp),
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.text else colors.muted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        SettingsFormField(
            label = "显示名称（可选）",
            value = state.profileName,
            onChange = { onAction(SettingsAction.UpdateProfileName(it)) },
            placeholder = "例如：通义 Qwen 3.8",
            colors = colors,
        )
        Spacer(Modifier.height(8.dp))
        SettingsFormField(
            label = "API 地址 (HTTPS)",
            value = state.endpoint,
            onChange = { onAction(SettingsAction.UpdateEndpoint(it)) },
            placeholder = "https://...",
            colors = colors,
            testTag = "settings_endpoint_input",
        )
        Spacer(Modifier.height(8.dp))
        SettingsFormField(
            label = "模型标识",
            value = state.model,
            onChange = { onAction(SettingsAction.UpdateModel(it)) },
            placeholder = "qwen3.8-flash",
            colors = colors,
            testTag = "settings_model_input",
        )
        Spacer(Modifier.height(8.dp))
        SettingsFormField(
            label = if (state.modelConfig.hasCredential) "API Key（留空则沿用已加密密钥）" else "API Key",
            value = state.apiKey,
            onChange = { onAction(SettingsAction.UpdateApiKey(it)) },
            placeholder = "sk-...",
            colors = colors,
            secret = true,
            testTag = "settings_apikey_input",
        )

        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.error, color = colors.danger, fontSize = 12.5.sp)
        }
        if (state.notice != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.notice, color = colors.online, fontSize = 12.5.sp)
        }

        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            PillButton(
                label = if (state.testing) "测试中…" else "测试连接",
                bg = colors.surfaceAlt,
                fg = colors.text,
                enabled = !state.busy && !state.testing,
                modifier = Modifier.weight(0.9f),
                onClick = { onAction(SettingsAction.TestConnection) },
            )
            PillButton(
                label = if (state.busy) "保存中…" else "加密保存并启用",
                bg = colors.accentSoft,
                fg = colors.accent,
                enabled = !state.busy && !state.testing,
                modifier = Modifier.weight(1.3f),
                onClick = { onAction(SettingsAction.SaveModelProfile) },
            )
        }
    }
}

@Composable
internal fun SettingsGroupCard(
    title: String,
    colors: PocketRunColors,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = colors.muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsFormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
    secret: Boolean = false,
    testTag: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = colors.muted, fontSize = 12.sp)
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceAlt)
                .padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            if (value.isEmpty()) {
                Text(placeholder, color = colors.muted.copy(alpha = 0.7f), fontSize = 14.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = TextStyle(color = colors.text, fontSize = 14.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
            )
        }
    }
}
