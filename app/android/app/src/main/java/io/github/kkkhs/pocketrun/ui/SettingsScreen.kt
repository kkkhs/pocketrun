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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.kkkhs.pocketrun.AppControlMode
import io.github.kkkhs.pocketrun.PocketRunAccessibilityService
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import io.github.kkkhs.pocketrun.taskhost.ModelProfileSummary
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
        id = "qwen_omni",
        name = "通义 Qwen 3.8 Omni（识图）",
        endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen3.8-omni-flash",
        protocol = "openai",
    ),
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
        id = "gemini_flash",
        name = "Gemini 2.5 Flash（识图）",
        endpoint = "https://generativelanguage.googleapis.com/v1beta/openai",
        model = "gemini-2.5-flash",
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
    onOpenLiveScreen: () -> Unit = {},
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    val modelConfig by runtime.agent.modelConfig.collectAsState()
    val profiles by runtime.agent.modelProfiles.collectAsState()
    val approvalMode by runtime.agent.approvalMode.collectAsState()
    val themePref by runtime.agent.themePreference.collectAsState()
    val developerMode by runtime.agent.developerMode.collectAsState()
    val readiness by runtime.agent.readiness.collectAsState()
    val a11yState by runtime.agent.accessibilityState.collectAsState()
    val liveState by runtime.liveScreen.state.collectAsState()
    val controlMode by runtime.agent.appControlMode.collectAsState()
    val showCursor by runtime.agent.showCursorOverlay.collectAsState()
    val showCaption by runtime.agent.showCaptionOverlay.collectAsState()
    val liveTts by runtime.agent.liveVoicePlayback.collectAsState()

    var profileId by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf("") }
    var endpoint by remember(modelConfig.endpoint) { mutableStateOf(modelConfig.endpoint) }
    var model by remember(modelConfig.model) { mutableStateOf(modelConfig.model) }
    var protocol by remember(modelConfig.protocol) { mutableStateOf(modelConfig.protocol) }
    var apiKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDeleteProfile by remember { mutableStateOf<ModelProfileSummary?>(null) }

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
                                    text = if (developerMode) {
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
                                    .clickable(enabled = !busy) { pendingDeleteProfile = item }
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PillButton(
                        label = if (testing) "测试中…" else "测试连接",
                        bg = colors.surfaceAlt,
                        fg = colors.text,
                        enabled = !busy && !testing,
                        modifier = Modifier.weight(0.9f),
                        onClick = {
                            scope.launch {
                                testing = true
                                error = null
                                notice = null
                                runCatching {
                                    runtime.agent.testModelConnection(
                                        endpoint = endpoint,
                                        model = model,
                                        apiKey = apiKey,
                                        protocol = protocol,
                                    )
                                }.onSuccess { ms ->
                                    notice = "✓ 连接成功（${ms}ms），接口与密钥均可正常使用。"
                                }.onFailure {
                                    error = it.message ?: "连接测试失败，请检查地址与密钥。"
                                }
                                testing = false
                            }
                        },
                    )
                    PillButton(
                        label = if (busy) "保存中…" else "加密保存并启用",
                        bg = colors.accentSoft,
                        fg = colors.accent,
                        enabled = !busy && !testing,
                        modifier = Modifier.weight(1.3f),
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
            }

            // Approval mode card
            SettingsGroupCard(title = "工具执行审批策略", colors = colors) {
                val modes = listOf(
                    Triple(ChatApprovalMode.ASK_SENSITIVE, "默认（每次确认）", "写入文件、跑命令、操作应用前逐次弹出审批"),
                    Triple(ChatApprovalMode.AUTO_SAFE, "智能（日常免批 · 推荐）", "联网检索、读文件与记忆自动放行，修改、定时与操作应用仍需确认"),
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

            // Realtime Live Screen & Control Engine card
            SettingsGroupCard(title = "实时看屏与手机操控", colors = colors) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenLiveScreen)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("实时语音看屏控机（免无线调试）", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = when {
                                liveState.active -> "运行中 · ${liveState.stageLabel}"
                                a11yState.connected -> "无障碍手势已开启 · 点击立即启动悬浮看屏"
                                else -> "开启系统无障碍即可看当前屏并配合操作指针执行"
                            },
                            color = if (liveState.active || a11yState.connected) colors.online else colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Column(modifier = Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("手机操作方式", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceAlt)
                            .padding(3.dp),
                    ) {
                        AppControlMode.entries.forEach { mode ->
                            val selected = controlMode == mode
                            val shortLabel = when (mode) {
                                AppControlMode.AUTO -> "智能优先"
                                AppControlMode.ACCESSIBILITY -> "无障碍直控"
                                AppControlMode.VIRTUAL_DISPLAY -> "后台分身"
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) colors.surface else Color.Transparent)
                                    .clickable { runtime.agent.setAppControlMode(mode) }
                                    .padding(vertical = 7.dp),
                            ) {
                                Text(
                                    text = shortLabel,
                                    color = if (selected) colors.text else colors.muted,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    Text(controlMode.description, color = colors.muted, fontSize = 12.sp)
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { runtime.agent.setShowCursorOverlay(!showCursor) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("操作指针动效", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("点击与滑动时在屏幕显示蓝色光圈和轨迹", color = colors.muted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = showCursor,
                        onCheckedChange = { runtime.agent.setShowCursorOverlay(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = colors.accent),
                    )
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { runtime.agent.setShowCaptionOverlay(!showCaption) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("悬浮字幕控制窗", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("零额外权限浮在应用上方，支持收起与一键停止", color = colors.muted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = showCaption,
                        onCheckedChange = { runtime.agent.setShowCaptionOverlay(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = colors.accent),
                    )
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { runtime.agent.setLiveVoicePlayback(!liveTts) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("控屏语音播报", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("实时看屏回答完后自动用语音念出结论", color = colors.muted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = liveTts,
                        onCheckedChange = { runtime.agent.setLiveVoicePlayback(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = colors.accent),
                    )
                }
            }

            // Device & Engine capabilities card
            SettingsGroupCard(title = "本机能力与高级选项", colors = colors) {
                val vdReady = readiness.displayReady &&
                    readiness.displayId != PocketRunAccessibilityService.ACCESSIBILITY_DISPLAY_ID
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenWireless)
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("手机分身（后台无线 ADB 虚拟屏）", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (vdReady) "已就绪 · 可后台操控第三方应用不打扰主屏" else "进阶选项：让 AI 在后台独立虚拟屏操作其他 App",
                            color = if (vdReady) colors.online else colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                    ChevronIcon(colors.muted, "right", 13.dp)
                }
                HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { runtime.agent.setDeveloperMode(!developerMode) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("开发者模式", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text("显示模型原始标识、协议细节与原生内核诊断入口", color = colors.muted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = developerMode,
                        onCheckedChange = { runtime.agent.setDeveloperMode(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accent,
                        ),
                    )
                }
                if (developerMode) {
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
                            Text("查看 UID / 无线 ADB / PRoot Rootfs 诊断状态", color = colors.muted, fontSize = 12.sp)
                        }
                        ChevronIcon(colors.muted, "right", 13.dp)
                    }
                }
            }
        }
    }

    pendingDeleteProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProfile = null },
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
                TextButton(onClick = {
                    val id = target.id
                    pendingDeleteProfile = null
                    scope.launch {
                        busy = true
                        runCatching { runtime.agent.deleteModelProfile(id) }
                            .onFailure { error = it.message }
                        busy = false
                    }
                }) {
                    Text("确认删除", color = colors.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProfile = null }) {
                    Text("取消", color = colors.muted)
                }
            },
        )
    }
}

private fun settingsProfileHint(model: String): String = when {
    model.contains("omni", ignoreCase = true) || model.contains("vl", ignoreCase = true) ||
        model.contains("gemini", ignoreCase = true) || model.contains("gpt-4o", ignoreCase = true) ->
        "多模态 · 支持识图、联网与日常对话"
    model.contains("max", ignoreCase = true) || model.contains("pro", ignoreCase = true) ||
        model.contains("sonnet", ignoreCase = true) || model.contains("opus", ignoreCase = true) ->
        "深度思考 · 适合复杂分析与长任务"
    model.contains("flash", ignoreCase = true) || model.contains("mini", ignoreCase = true) ->
        "极速响应 · 适合日常问答与联网调研"
    else -> "智能通用模式"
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
