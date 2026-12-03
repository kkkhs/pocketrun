package io.github.kkkhs.pocketrun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import kotlinx.coroutines.launch

internal data class ModelPresetItem(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val protocol: String,
)

internal val BUILTIN_MODEL_PRESETS = listOf(
    ModelPresetItem(
        id = "qwen_flash",
        name = "通义 Qwen 3.8",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-flash",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "qwen_max",
        name = "通义 Qwen 3.8 Max",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-max",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "deepseek",
        name = "DeepSeek Chat",
        endpoint = "https://api.deepseek.com/v1",
        model = "deepseek-chat",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "openai",
        name = "OpenAI GPT-4o",
        endpoint = "https://api.openai.com/v1",
        model = "gpt-4o-mini",
        protocol = "openai",
    ),
    ModelPresetItem(
        id = "anthropic",
        name = "Claude Sonnet",
        endpoint = "https://api.anthropic.com",
        model = "claude-sonnet-4-5",
        protocol = "anthropic",
    ),
)

@Composable
internal fun SettingsScreen(
    runtime: PocketRunRuntime,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenWireless: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val modelConfig by runtime.agent.modelConfig.collectAsState()
    val profiles by runtime.agent.modelProfiles.collectAsState()
    val approvalMode by runtime.agent.approvalMode.collectAsState()
    val themePref by runtime.agent.themePreference.collectAsState()
    val readiness by runtime.agent.readiness.collectAsState()

    var profileId by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf("") }
    var endpoint by remember(modelConfig.endpoint) { mutableStateOf(modelConfig.endpoint) }
    var model by remember(modelConfig.model) { mutableStateOf(modelConfig.model) }
    var protocol by remember(modelConfig.protocol) { mutableStateOf(modelConfig.protocol) }
    var apiKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val pageBg = if (colors.dark) colors.background else Color(0xFFF7F9FC)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Header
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
            // Saved profiles card
            if (profiles.isNotEmpty()) {
                SettingsGroupCard(title = "已加密保存的模型配置", colors = colors) {
                    profiles.forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) {
                                    scope.launch {
                                        busy = true
                                        error = null
                                        runCatching { runtime.agent.activateModelProfile(item.id) }
                                            .onSuccess { notice = "已切换到 ${item.name.ifBlank { item.settings.model }}" }
                                            .onFailure { error = it.message }
                                        busy = false
                                    }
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
                                    text = "${item.settings.model} · ${item.settings.protocol.wireName.uppercase()}",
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
                                    .clickable(enabled = !busy) {
                                        scope.launch {
                                            busy = true
                                            runCatching { runtime.agent.deleteModelProfile(item.id) }
                                                .onFailure { error = it.message }
                                            busy = false
                                        }
                                    }
                                    .padding(6.dp),
                            ) {
                                TrashIcon(colors.muted, 14.dp)
                            }
                        }
                    }
                }
            }

            // Add / update model card
            SettingsGroupCard(title = "添加或更新模型（Android Keystore 加密）", colors = colors) {
                // Quick presets strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BUILTIN_MODEL_PRESETS.forEach { preset ->
                        val selected = model == preset.model && protocol == preset.protocol
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    profileId = preset.id
                                    profileName = preset.name
                                    endpoint = preset.endpoint
                                    model = preset.model
                                    protocol = preset.protocol
                                }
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

                // Protocol segmented toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .padding(3.dp),
                ) {
                    listOf("OpenAI 兼容" to "openai", "Anthropic" to "anthropic").forEach { (label, wire) ->
                        val selected = protocol == wire
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) colors.surface else Color.Transparent)
                                .clickable { protocol = wire }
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
                FormField("显示名称（可选）", profileName, { profileName = it }, "例如：通义 Qwen 3.8", colors)
                Spacer(Modifier.height(8.dp))
                FormField("API 地址 (HTTPS)", endpoint, { endpoint = it }, "https://...", colors)
                Spacer(Modifier.height(8.dp))
                FormField("模型标识", model, { model = it }, "qwen3.8-flash", colors)
                Spacer(Modifier.height(8.dp))
                FormField(
                    label = if (modelConfig.hasCredential) "API Key（留空则沿用已加密密钥）" else "API Key",
                    value = apiKey,
                    onChange = { apiKey = it },
                    placeholder = "sk-...",
                    colors = colors,
                    secret = true,
                )

                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, color = colors.danger, fontSize = 12.5.sp)
                }
                if (notice != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(notice!!, color = colors.online, fontSize = 12.5.sp)
                }

                Spacer(Modifier.height(12.dp))
                PillButton(
                    label = if (busy) "正在加密保存…" else "加密保存并启用",
                    bg = colors.accentSoft,
                    fg = colors.accent,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            busy = true
                            error = null
                            notice = null
                            runCatching {
                                runtime.agent.saveModelProfile(
                                    id = profileId,
                                    name = profileName.ifBlank { model.trim() },
                                    endpoint = endpoint,
                                    model = model,
                                    apiKey = apiKey,
                                    protocol = protocol,
                                )
                            }.onSuccess {
                                apiKey = ""
                                notice = "已使用 Android Keystore 加密保存并激活。"
                            }.onFailure {
                                error = it.message ?: "保存失败。"
                            }
                            busy = false
                        }
                    },
                )
            }

            // Approval mode card
            SettingsGroupCard(title = "工具执行审批策略", colors = colors) {
                val modes = listOf(
                    Triple(ChatApprovalMode.ASK_SENSITIVE, "默认（每次确认）", "写入文件、跑命令、操作应用前逐次弹出审批"),
                    Triple(ChatApprovalMode.AUTO_SAFE, "智能（只读免批）", "查看文件/屏幕自动放行，修改与点击仍需审批"),
                    Triple(ChatApprovalMode.TURBO, "全自动（连续执行）", "适合信任任务，自动放行工具调用并支持随时暂停"),
                )
                modes.forEachIndexed { idx, (mode, title, desc) ->
                    if (idx > 0) HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { runtime.agent.setApprovalMode(mode) }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                            Text(desc, color = colors.muted, fontSize = 12.sp)
                        }
                        if (approvalMode == mode) {
                            CheckIcon(colors.accent, 16.dp)
                        }
                    }
                }
            }

            // Appearance card
            SettingsGroupCard(title = "外观主题", colors = colors) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceAlt)
                        .padding(3.dp),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        val selected = themePref == pref
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) colors.surface else Color.Transparent)
                                .clickable { runtime.agent.setThemePreference(pref) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                text = pref.label,
                                color = if (selected) colors.text else colors.muted,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            // Device & Engine capabilities card
            SettingsGroupCard(title = "本机能力与诊断", colors = colors) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenWireless)
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("手机分身（后台虚拟屏）", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (readiness.displayReady) "已就绪 · 虚拟屏 #${readiness.displayId}" else "点击开启无线调试与手机分身",
                            color = if (readiness.displayReady) colors.online else colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDiagnostics)
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("原生内核状态与 Linux 沙箱", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text("纯 Kotlin + Jetpack Compose · 查看 UID / ADB / Rootfs", color = colors.muted, fontSize = 12.sp)
                    }
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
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
private fun FormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
    secret: Boolean = false,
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
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
