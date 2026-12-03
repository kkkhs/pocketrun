package io.github.kkkhs.pocketrun.ui

import android.app.Activity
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import io.github.kkkhs.pocketrun.PocketRunRuntime
import kotlinx.coroutines.launch

@Composable
internal fun OnboardingScreen(
    runtime: PocketRunRuntime,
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
                PocketRunBrandMark(size = 86.dp)
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "你好，我是 PocketRun",
                    color = colors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "装进口袋的纯原生 Android AI 助手\n端侧加密记忆 · 后台手机分身 · 私有工作区",
                    color = colors.muted,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(36.dp))
                PillButton(
                    label = "开始配置模型",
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
                                .background(if (active) colors.accentSoft else colors.surface)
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
                        .background(colors.surface)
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

                PillButton(
                    label = if (busy) "正在加密保存…" else "保存并进入对话",
                    bg = colors.accent,
                    fg = Color.White,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            busy = true
                            error = null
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
            runtime = runtime,
            activity = activity,
            onDismiss = { showWirelessSheet = false },
            onReady = { showWirelessSheet = false },
        )
    }
}
