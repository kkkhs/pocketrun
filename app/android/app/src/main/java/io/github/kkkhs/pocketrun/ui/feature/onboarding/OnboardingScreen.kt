package io.github.kkkhs.pocketrun.ui.feature.onboarding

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.feature.settings.BUILTIN_MODEL_PRESETS
import io.github.kkkhs.pocketrun.ui.feature.sheets.WirelessSetupSheet
import io.github.kkkhs.pocketrun.ui.theme.GlobeIcon
import io.github.kkkhs.pocketrun.ui.theme.ImageIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunBrandMark
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.theme.SparkleIcon

@Composable
internal fun OnboardingRoute(
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    onFinished: () -> Unit,
) {
    val viewModel: OnboardingViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                OnboardingEffect.Finished -> onFinished()
            }
        }
    }

    OnboardingScreenContent(
        state = state,
        viewModelFactory = viewModelFactory,
        activity = activity,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun OnboardingScreenContent(
    state: OnboardingUiState,
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    onAction: (OnboardingAction) -> Unit,
) {
    val colors = LocalPocketColors.current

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
        if (state.step == OnboardingStep.WELCOME) {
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
                    onClick = { onAction(OnboardingAction.ProceedToModelSetup) },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "稍后配置，先进入主页",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clickable { onAction(OnboardingAction.Skip) }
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
                        val active = state.selectedPreset.id == preset.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) colors.accentSoft else colors.surfaceAlt)
                                .clickable { onAction(OnboardingAction.SelectPreset(preset)) }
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
                    CompactTextInput(
                        value = state.endpoint,
                        onValueChange = { onAction(OnboardingAction.UpdateEndpoint(it)) },
                        placeholder = "HTTPS 接口地址",
                        colors = colors,
                        bg = colors.surfaceAlt,
                        inputTestTag = "onboarding_endpoint_input",
                    )
                    CompactTextInput(
                        value = state.model,
                        onValueChange = { onAction(OnboardingAction.UpdateModel(it)) },
                        placeholder = "模型名称",
                        colors = colors,
                        bg = colors.surfaceAlt,
                        inputTestTag = "onboarding_model_input",
                    )
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(colors.surfaceAlt)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        if (state.apiKey.isEmpty()) Text("粘贴 API Key (sk-...)", color = colors.muted, fontSize = 14.sp)
                        BasicTextField(
                            value = state.apiKey,
                            onValueChange = { onAction(OnboardingAction.UpdateApiKey(it)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            textStyle = TextStyle(color = colors.text, fontSize = 14.5.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_apikey_input"),
                        )
                    }
                }

                if (state.error != null) Text(state.error, color = colors.danger, fontSize = 13.sp)
                if (state.notice != null) Text(state.notice, color = colors.online, fontSize = 13.sp)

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
                        onClick = { onAction(OnboardingAction.TestConnection) },
                    )
                    PillButton(
                        label = if (state.busy) "保存中…" else "保存并进入对话",
                        bg = colors.accent,
                        fg = Color.White,
                        enabled = !state.busy && !state.testing,
                        modifier = Modifier.weight(1.3f),
                        onClick = { onAction(OnboardingAction.SaveAndFinish) },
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
                        modifier = Modifier
                            .clickable { onAction(OnboardingAction.OpenWirelessSheet) }
                            .padding(vertical = 6.dp),
                    )
                    Text(
                        text = "跳过",
                        color = colors.muted,
                        fontSize = 13.5.sp,
                        modifier = Modifier
                            .clickable { onAction(OnboardingAction.Skip) }
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }
    }

    if (state.showWirelessSheet) {
        WirelessSetupSheet(
            viewModelFactory = viewModelFactory,
            activity = activity,
            onDismiss = { onAction(OnboardingAction.DismissWirelessSheet) },
            onReady = { onAction(OnboardingAction.DismissWirelessSheet) },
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
