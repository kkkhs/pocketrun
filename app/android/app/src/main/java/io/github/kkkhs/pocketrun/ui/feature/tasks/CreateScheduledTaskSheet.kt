package io.github.kkkhs.pocketrun.ui.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kkkhs.pocketrun.taskhost.ScheduleKind
import io.github.kkkhs.pocketrun.taskhost.ScheduledTask
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors
import io.github.kkkhs.pocketrun.ui.components.CircleCloseButton
import io.github.kkkhs.pocketrun.ui.components.CompactTextInput
import io.github.kkkhs.pocketrun.ui.components.PillButton
import io.github.kkkhs.pocketrun.ui.components.SheetDragHandle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateScheduledTaskSheet(
    colors: PocketRunColors,
    initialTask: ScheduledTask? = null,
    onDismiss: () -> Unit,
    onSave: (title: String, prompt: String, kind: ScheduleKind, hour: Int, minute: Int, intervalHours: Int) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(initialTask?.id) { mutableStateOf(initialTask?.title.orEmpty()) }
    var prompt by remember(initialTask?.id) { mutableStateOf(initialTask?.prompt.orEmpty()) }
    var kind by remember(initialTask?.id) { mutableStateOf(initialTask?.scheduleKind ?: ScheduleKind.DAILY) }
    var hourText by remember(initialTask?.id) {
        mutableStateOf(String.format(Locale.US, "%02d", initialTask?.hour ?: 8))
    }
    var minuteText by remember(initialTask?.id) {
        mutableStateOf(String.format(Locale.US, "%02d", initialTask?.minute ?: 30))
    }
    var intervalHours by remember(initialTask?.id) { mutableIntStateOf(initialTask?.intervalHours ?: 4) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = { SheetDragHandle(colors) },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (initialTask != null) "编辑定时助手任务" else "新建定时助手任务",
                    color = colors.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                CircleCloseButton(colors = colors, onClick = onDismiss)
            }

            CompactTextInput(
                value = title,
                onValueChange = { title = it; error = null },
                placeholder = "任务名称，如：每日科技早报",
                colors = colors,
                bg = colors.surfaceAlt,
                inputTestTag = "task_sheet_title",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (prompt.isEmpty()) {
                    Text(
                        text = "到点后让 PocketRun 做什么？（例如：联网搜集今天最值得关注的 AI 新闻并总结成 3 条要点）",
                        color = colors.muted,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    )
                }
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it; error = null },
                    minLines = 3,
                    maxLines = 5,
                    textStyle = TextStyle(color = colors.text, fontSize = 14.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_sheet_prompt"),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceAlt)
                    .padding(3.dp),
            ) {
                listOf(
                    "每天" to ScheduleKind.DAILY,
                    "每 N 小时" to ScheduleKind.INTERVAL_HOURS,
                    "单次" to ScheduleKind.ONCE,
                ).forEach { (label, option) ->
                    val selected = kind == option
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.surface else Color.Transparent)
                            .clickable { kind = option }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.accent else colors.muted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            if (kind == ScheduleKind.INTERVAL_HOURS) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    listOf(1, 2, 4, 6, 12, 24).forEach { h ->
                        val selected = intervalHours == h
                        Text(
                            text = "每 ${h} 小时",
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                .clickable { intervalHours = h }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    listOf("08:00", "08:30", "12:00", "18:00", "21:30").forEach { preset ->
                        val parts = preset.split(":")
                        val selected = hourText.padStart(2, '0') == parts[0] && minuteText.padStart(2, '0') == parts[1]
                        Text(
                            text = preset,
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.accentSoft else colors.surfaceAlt)
                                .clickable {
                                    hourText = parts[0]
                                    minuteText = parts[1]
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("触发时间", color = colors.muted, fontSize = 13.sp)
                    SmallNumberBox(
                        value = hourText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hourText = it },
                        placeholder = "08",
                        colors = colors,
                    )
                    Text(":", color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    SmallNumberBox(
                        value = minuteText,
                        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minuteText = it },
                        placeholder = "30",
                        colors = colors,
                    )
                    Text("（24 小时制）", color = colors.muted, fontSize = 12.sp)
                }
            }

            if (error != null) {
                Text(error!!, color = colors.danger, fontSize = 12.5.sp)
            }

            PillButton(
                label = if (initialTask != null) "保存修改" else "创建并启用定时任务",
                bg = colors.accent,
                fg = Color.White,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val cleanTitle = title.trim()
                    val cleanPrompt = prompt.trim()
                    if (cleanTitle.isEmpty()) {
                        error = "请填写任务名称。"
                        return@PillButton
                    }
                    if (cleanPrompt.isEmpty()) {
                        error = "请填写到点后要执行的指令内容。"
                        return@PillButton
                    }
                    val h = (hourText.toIntOrNull() ?: 8).coerceIn(0, 23)
                    val m = (minuteText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    onSave(cleanTitle, cleanPrompt, kind, h, m, intervalHours)
                },
            )
        }
    }
}

@Composable
internal fun SmallNumberBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    colors: PocketRunColors,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceAlt)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(vertical = 8.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = colors.muted, fontSize = 14.5.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}
