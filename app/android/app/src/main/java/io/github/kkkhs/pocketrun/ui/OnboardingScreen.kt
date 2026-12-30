package io.github.kkkhs.pocketrun.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import io.github.kkkhs.pocketrun.PocketRunRuntime
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupSheet
import kotlinx.coroutines.launch

@Composable
internal fun OnboardingScreen(
    runtime: PocketRunRuntime,
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    onFinished: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf("welcome") }
    var selectedPreset by remember { mutableStateOf(BUILTIN_MODEL_PRESETS.first()) }
    var endpoint by remember { mutableStateOf(BUILTIN_MODEL_PRESETS.first().endpoint) }
    var model by remember { mutableStateOf(BUILTIN_MODEL_PRESETS.first().model) }
    var protocol by remember { mutableStateOf(BUILTIN_MODEL_PRESETS.first().protocol) }
    var apiKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showWirelessSheet by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(colors.welcomeMistTop, colors.welcomeMistTop, colors.welcomeMistBottom),
                ),
            )
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        if (step == "welcome") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
            ) {
                PocketRunBrandMark(size = 82.dp)
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "你好，我是 PocketRun",
                    color = colors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "你的随身 AI 助手 · 轻量隐私，装进口袋就出发",
                    color = colors.muted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OnboardingFeatureRow(
                        title = "拍照识图与截图总结",
                        subtitle = "拍小票、菜单、长图或直接从相册分享，秒提重点",
                        icon = { ImageIcon(colors.accent, 17.dp) },
                        colors = colors,
                    )
                    OnboardingFeatureRow(
                        title = "实时联网与每日早报",
                        subtitle = "一句话查最新热点，或定好每天早 8:30 自动推送",
                        icon = { GlobeIcon(colors.accent, 17.dp) },
                        colors = colors,
                    )
                    OnboardingFeatureRow(
                        title = "越用越懂你的随身习惯",
                        subtitle = "自动记住你的偏好与风格，数据全程本机加密",
                        icon = { SparkleIcon(colors.accent, 16.dp) },
                        colors = colors,
                    )
                }
                Spacer(Modifier.height(28.dp))
                PillButton(
                    label = "1 分钟连上 AI 开始使用",
                    bg = colors.accent,
                    fg = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { step = "model" },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "稍后配置，先进入主页",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clickable(onClick = onFinished)
                        .padding(vertical = 8.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("连接你的大模型", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "密钥使用 Android Keystore 硬件级加密存储在本机，绝不上传第三方服务器。",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BUILTIN_MODEL_PRESETS.forEach { preset ->
                        val active = selectedPreset.id == preset.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    selectedPreset = preset
                                    endpoint = preset.endpoint
                                    model = preset.model
                                    protocol = preset.protocol
                                }
                                .padding(horizontal = 13.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = preset.name,
                                color = if (active) colors.accent else colors.text,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.cardElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CompactTextInput(endpoint, { endpoint = it }, "HTTPS 接口地址", colors, colors.surfaceAlt)
                    CompactTextInput(model, { model = it }, "模型名称", colors, colors.surfaceAlt)
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(colors.surfaceAlt)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        if (apiKey.isEmpty()) Text("粘贴 API Key (sk-...)", color = colors.muted, fontSize = 14.sp)
                        BasicTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            textStyle = TextStyle(color = colors.text, fontSize = 14.5.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (error != null) Text(error!!, color = colors.danger, fontSize = 13.sp)
                if (notice != null) Text(notice!!, color = colors.online, fontSize = 13.sp)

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
                                    notice = "✓ 连接成功（${ms}ms），可以安心保存！"
                                }.onFailure {
                                    error = it.message ?: "连接失败，请核对地址与 API Key。"
                                }
                                testing = false
                            }
                        },
                    )
                    PillButton(
                        label = if (busy) "保存中…" else "保存并进入对话",
                        bg = colors.accent,
                        fg = Color.White,
                        enabled = !busy && !testing,
                        modifier = Modifier.weight(1.3f),
                        onClick = {
                            scope.launch {
                                busy = true
                                error = null
                                notice = null
                                runCatching {
                                    runtime.agent.saveModelProfile(
                                        id = selectedPreset.id,
                                        name = selectedPreset.name,
                                        endpoint = endpoint,
                                        model = model,
                                        apiKey = apiKey,
                                        protocol = protocol,
                                    )
                                }.onSuccess {
                                    onFinished()
                                }.onFailure {
                                    error = it.message ?: "请检查 API 地址与有效的 API Key。"
                                }
                                busy = false
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "顺便开启手机分身 ›",
                        color = colors.accent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { showWirelessSheet = true }.padding(vertical = 6.dp),
                    )
                    Text(
                        text = "跳过",
                        color = colors.muted,
                        fontSize = 13.5.sp,
                        modifier = Modifier.clickable(onClick = onFinished).padding(vertical = 6.dp),
                    )
                }
            }
        }
    }

    if (showWirelessSheet) {
        WirelessSetupSheet(
            viewModelFactory = viewModelFactory,
            activity = activity,
            onDismiss = { showWirelessSheet = false },
            onReady = { showWirelessSheet = false },
        )
    }
}

@Composable
private fun OnboardingFeatureRow(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    colors: PocketRunColors,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardElevated)
            .border(0.8.dp, colors.hairline, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.accentSoft),
        ) {
            icon()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}
