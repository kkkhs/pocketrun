package io.github.kkkhs.pocketrun.ui.components

import io.github.kkkhs.pocketrun.ui.theme.CheckIcon
import io.github.kkkhs.pocketrun.ui.theme.CopyIcon
import io.github.kkkhs.pocketrun.ui.theme.LocalPocketColors
import io.github.kkkhs.pocketrun.ui.theme.PocketRunColors

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class Bullet(val text: String) : MarkdownBlock()
    data class Numbered(val number: String, val text: String) : MarkdownBlock()
    data class Quote(val text: String) : MarkdownBlock()
    data class Code(val language: String, val content: String) : MarkdownBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock()
    data object Divider : MarkdownBlock()
}

internal fun parseMarkdownBlocks(raw: String): List<MarkdownBlock> {
    val lines = raw.replace("\r\n", "\n").split("\n")
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        if (trimmed.isEmpty()) {
            i++
            continue
        }
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines += lines[i]
                i++
            }
            if (i < lines.size) i++
            blocks += MarkdownBlock.Code(lang, codeLines.joinToString("\n"))
            continue
        }
        if (trimmed.matches(Regex("^[-*_]{3,}$"))) {
            blocks += MarkdownBlock.Divider
            i++
            continue
        }
        val headingMatch = Regex("^(#{1,4})\\s+(.+)$").find(trimmed)
        if (headingMatch != null) {
            blocks += MarkdownBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim())
            i++
            continue
        }
        // GFM table detection
        if (trimmed.contains("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
            val headers = splitTableRow(trimmed)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().contains("|") && lines[i].trim().isNotEmpty()) {
                rows += splitTableRow(lines[i].trim())
                i++
            }
            blocks += MarkdownBlock.Table(headers, rows)
            continue
        }
        if (trimmed.startsWith("> ")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines += lines[i].trim().removePrefix(">").trim()
                i++
            }
            blocks += MarkdownBlock.Quote(quoteLines.joinToString("\n"))
            continue
        }
        val bulletMatch = Regex("^[-*•]\\s+(.+)$").find(trimmed)
        if (bulletMatch != null) {
            blocks += MarkdownBlock.Bullet(bulletMatch.groupValues[1])
            i++
            continue
        }
        val numMatch = Regex("^(\\d+[.)])\\s+(.+)$").find(trimmed)
        if (numMatch != null) {
            blocks += MarkdownBlock.Numbered(numMatch.groupValues[1], numMatch.groupValues[2])
            i++
            continue
        }
        val paraLines = mutableListOf(line)
        i++
        while (i < lines.size) {
            val next = lines[i].trim()
            if (next.isEmpty() || next.startsWith("```") || next.startsWith("#") ||
                next.startsWith(">") || next.matches(Regex("^[-*•]\\s+.*")) ||
                next.matches(Regex("^\\d+[.)]\\s+.*")) || next.matches(Regex("^[-*_]{3,}$")) ||
                (next.contains("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1]))
            ) {
                break
            }
            paraLines += lines[i]
            i++
        }
        blocks += MarkdownBlock.Paragraph(paraLines.joinToString("\n"))
    }
    return blocks
}

private fun isTableSeparator(line: String): Boolean {
    val trimmed = line.trim().trim('|')
    if (trimmed.isEmpty()) return false
    val parts = trimmed.split("|")
    return parts.isNotEmpty() && parts.all { it.trim().matches(Regex("^:?-{2,}:?$")) }
}

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split("|").map { it.trim() }

internal data class ParsedInlineLink(
    val label: String,
    val url: String,
    val nextIndex: Int,
)

internal fun isSafeClickableUrl(url: String): Boolean {
    val lower = url.trim().lowercase()
    return (lower.startsWith("https://") || lower.startsWith("http://")) &&
        lower.length > 10 &&
        !lower.any { it.isWhitespace() }
}

internal fun parseMarkdownLinkAt(text: String, start: Int): ParsedInlineLink? {
    if (start >= text.length || text[start] != '[') return null
    val closeBracket = text.indexOf(']', start + 1)
    if (closeBracket <= start + 1 || closeBracket + 1 >= text.length || text[closeBracket + 1] != '(') return null
    val closeParen = text.indexOf(')', closeBracket + 2)
    if (closeParen <= closeBracket + 2) return null
    val label = text.substring(start + 1, closeBracket)
    val url = text.substring(closeBracket + 2, closeParen).trim()
    if (!isSafeClickableUrl(url)) return null
    return ParsedInlineLink(label = label, url = url, nextIndex = closeParen + 1)
}

internal fun parseBareUrlAt(text: String, start: Int): ParsedInlineLink? {
    if (!text.startsWith("https://", start) && !text.startsWith("http://", start)) return null
    var end = start
    while (end < text.length) {
        val ch = text[end]
        if (ch.isWhitespace() || ch in setOf('<', '>', '"', '\'', '（', '）', '，', '。', '；', '、', '！', '？', '」', '』', '】')) {
            break
        }
        end++
    }
    var trimmedEnd = end
    while (trimmedEnd > start && text[trimmedEnd - 1] in setOf('.', ',', ';', ':', '!', '?', ')', ']')) {
        trimmedEnd--
    }
    val url = text.substring(start, trimmedEnd)
    if (!isSafeClickableUrl(url)) return null
    return ParsedInlineLink(label = url, url = url, nextIndex = trimmedEnd)
}

@Composable
private fun inlineMarkdown(text: String, colors: PocketRunColors): AnnotatedString {
    return remember(text, colors.dark) {
        val linkStyle = TextLinkStyles(
            style = SpanStyle(
                color = colors.accent,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            ),
        )
        buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val mdLink = if (text[i] == '[') parseMarkdownLinkAt(text, i) else null
                val bareLink = if (mdLink == null && (text[i] == 'h' || text[i] == 'H')) parseBareUrlAt(text, i) else null
                when {
                    mdLink != null -> {
                        withLink(LinkAnnotation.Url(url = mdLink.url, styles = linkStyle)) {
                            append(mdLink.label)
                        }
                        i = mdLink.nextIndex
                    }
                    bareLink != null -> {
                        withLink(LinkAnnotation.Url(url = bareLink.url, styles = linkStyle)) {
                            append(bareLink.label)
                        }
                        i = bareLink.nextIndex
                    }
                    text.startsWith("**", i) -> {
                        val end = text.indexOf("**", i + 2)
                        if (end > i + 2) {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.text)) {
                                append(text.substring(i + 2, end))
                            }
                            i = end + 2
                        } else {
                            append("**")
                            i += 2
                        }
                    }
                    text.startsWith("~~", i) -> {
                        val end = text.indexOf("~~", i + 2)
                        if (end > i + 2) {
                            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.muted)) {
                                append(text.substring(i + 2, end))
                            }
                            i = end + 2
                        } else {
                            append("~~")
                            i += 2
                        }
                    }
                    text[i] == '`' -> {
                        val end = text.indexOf('`', i + 1)
                        if (end > i + 1) {
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.5.sp,
                                    background = colors.codeBg,
                                    color = colors.accent,
                                ),
                            ) {
                                append(" ${text.substring(i + 1, end)} ")
                            }
                            i = end + 1
                        } else {
                            append('`')
                            i++
                        }
                    }
                    text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                        val end = text.indexOf('*', i + 1)
                        if (end > i + 1) {
                            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                append(text.substring(i + 1, end))
                            }
                            i = end + 1
                        } else {
                            append('*')
                            i++
                        }
                    }
                    else -> {
                        append(text[i])
                        i++
                    }
                }
            }
        }
    }
}

/**
 * Native 60/120fps paced streaming Markdown view.
 * Smoothly reveals incoming StateFlow tokens frame-by-frame (surrogate-pair safe) with frame-paced Compose animation.
 */
@Composable
fun StreamingMarkdownView(
    text: String,
    streaming: Boolean,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var shownLength by remember { mutableIntStateOf(if (streaming) 0 else text.length) }

    LaunchedEffect(text, streaming) {
        if (!streaming) {
            shownLength = text.length
            return@LaunchedEffect
        }
        if (shownLength > text.length) {
            shownLength = text.length
        }
        while (shownLength < text.length) {
            withFrameNanos {
                val remaining = text.length - shownLength
                val step = when {
                    remaining > 220 -> (remaining / 5).coerceAtLeast(18)
                    remaining > 80 -> 9
                    remaining > 28 -> 4
                    else -> 2
                }
                var next = (shownLength + step).coerceAtMost(text.length)
                // Avoid splitting a UTF-16 surrogate pair (e.g., emoji).
                if (next in 1 until text.length && Character.isHighSurrogate(text[next - 1])) {
                    next++
                }
                shownLength = next.coerceAtMost(text.length)
            }
        }
    }

    val visibleText = if (streaming && shownLength < text.length) text.substring(0, shownLength) else text
    MarkdownView(
        text = visibleText,
        onCopyCode = onCopyCode,
        modifier = modifier,
    )
}

@Composable
fun MarkdownView(
    text: String,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val blocks = remember(text) { parseMarkdownBlocks(text) }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val size = when (block.level) {
                            1 -> 20.sp
                            2 -> 17.5.sp
                            else -> 16.sp
                        }
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            color = colors.text,
                            fontSize = size,
                            lineHeight = size * 1.4f,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = inlineMarkdown(block.text, colors),
                            color = colors.text,
                            fontSize = 15.5.sp,
                            lineHeight = 25.5.sp,
                        )
                    }
                    is MarkdownBlock.Bullet -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "•",
                                color = colors.accent,
                                fontSize = 15.5.sp,
                                lineHeight = 25.5.sp,
                                modifier = Modifier.width(18.dp),
                            )
                            Text(
                                text = inlineMarkdown(block.text, colors),
                                color = colors.text,
                                fontSize = 15.5.sp,
                                lineHeight = 25.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MarkdownBlock.Numbered -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = block.number,
                                color = colors.muted,
                                fontSize = 14.5.sp,
                                lineHeight = 25.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.width(24.dp),
                            )
                            Text(
                                text = inlineMarkdown(block.text, colors),
                                color = colors.text,
                                fontSize = 15.5.sp,
                                lineHeight = 25.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MarkdownBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.surfaceAlt)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(colors.accent),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = inlineMarkdown(block.text, colors),
                                color = colors.textSecondary,
                                fontSize = 14.5.sp,
                                lineHeight = 23.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MarkdownBlock.Code -> {
                        CodeBlockCard(
                            language = block.language,
                            content = block.content,
                            onCopy = { onCopyCode(block.content) },
                        )
                    }
                    is MarkdownBlock.Table -> {
                        HairlineTable(headers = block.headers, rows = block.rows)
                    }
                    MarkdownBlock.Divider -> {
                        HorizontalDivider(color = colors.hairline, thickness = 1.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String,
    content: String,
    onCopy: () -> Unit,
) {
    val colors = LocalPocketColors.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.codeBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "code" },
                color = colors.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onCopy()
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                if (copied) {
                    CheckIcon(color = colors.online, size = 12.dp)
                    Text("已复制", color = colors.online, fontSize = 12.sp)
                } else {
                    CopyIcon(color = colors.muted, size = 12.dp)
                    Text("复制", color = colors.muted, fontSize = 12.sp)
                }
            }
        }
        HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = content,
                color = colors.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun HairlineTable(
    headers: List<String>,
    rows: List<List<String>>,
) {
    val colors = LocalPocketColors.current
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    val fitToWidth = colCount <= 3
    Column(
        modifier = if (fitToWidth) {
            Modifier.fillMaxWidth()
        } else {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        },
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            for (c in 0 until colCount) {
                Text(
                    text = headers.getOrElse(c) { "" },
                    color = colors.muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = (if (fitToWidth) Modifier.weight(1f) else Modifier.width(120.dp))
                        .padding(end = 12.dp),
                )
            }
        }
        HorizontalDivider(color = colors.border, thickness = 1.dp)
        rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                for (c in 0 until colCount) {
                    Text(
                        text = inlineMarkdown(row.getOrElse(c) { "" }, colors),
                        color = colors.text,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        modifier = (if (fitToWidth) Modifier.weight(1f) else Modifier.width(120.dp))
                            .padding(end = 12.dp),
                    )
                }
            }
            HorizontalDivider(color = colors.hairline, thickness = 0.7.dp)
        }
    }
}
