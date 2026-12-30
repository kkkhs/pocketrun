package io.github.kkkhs.pocketrun.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kkkhs.pocketrun.R

@Composable
fun PocketRunBrandMark(
    size: Dp = 74.dp,
    dark: Boolean = LocalPocketColors.current.dark,
    modifier: Modifier = Modifier,
) {
    val radius = size * 0.25f
    val drawableRes = if (dark) R.drawable.pocketrun_logo_dark else R.drawable.pocketrun_logo
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (dark) 6.dp else 10.dp,
                shape = RoundedCornerShape(radius),
                ambientColor = Color(0x221967D2),
                spotColor = Color(0x281967D2),
            )
            .clip(RoundedCornerShape(radius))
            .background(if (dark) Color(0xFF1B2742) else Color(0xFFF3F8FF)),
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = "PocketRun Logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size),
        )
    }
}

@Composable
fun MenuIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sw = this.size.minDimension * 0.12f
        val x1 = this.size.width * 0.14f
        val x2 = this.size.width * 0.86f
        val xShort = this.size.width * 0.64f
        drawLine(color, Offset(x1, this.size.height * 0.34f), Offset(x2, this.size.height * 0.34f), sw, StrokeCap.Round)
        drawLine(color, Offset(x1, this.size.height * 0.66f), Offset(xShort, this.size.height * 0.66f), sw, StrokeCap.Round)
    }
}

@Composable
fun NewChatIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val boxPath = Path().apply {
            moveTo(w * 0.56f, h * 0.18f)
            lineTo(w * 0.22f, h * 0.18f)
            quadraticTo(w * 0.14f, h * 0.18f, w * 0.14f, h * 0.28f)
            lineTo(w * 0.14f, h * 0.78f)
            quadraticTo(w * 0.14f, h * 0.86f, w * 0.24f, h * 0.86f)
            lineTo(w * 0.74f, h * 0.86f)
            quadraticTo(w * 0.82f, h * 0.86f, w * 0.82f, h * 0.76f)
            lineTo(w * 0.82f, h * 0.44f)
        }
        drawPath(boxPath, color, style = stroke)
        drawLine(color, Offset(w * 0.42f, h * 0.58f), Offset(w * 0.84f, h * 0.16f), sw, StrokeCap.Round)
    }
}

@Composable
fun ChevronIcon(
    color: Color,
    direction: String = "down",
    size: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.14f
        val path = Path().apply {
            when (direction) {
                "right" -> {
                    moveTo(w * 0.34f, h * 0.2f)
                    lineTo(w * 0.68f, h * 0.5f)
                    lineTo(w * 0.34f, h * 0.8f)
                }
                "left" -> {
                    moveTo(w * 0.66f, h * 0.2f)
                    lineTo(w * 0.32f, h * 0.5f)
                    lineTo(w * 0.66f, h * 0.8f)
                }
                "up" -> {
                    moveTo(w * 0.2f, h * 0.64f)
                    lineTo(w * 0.5f, h * 0.34f)
                    lineTo(w * 0.8f, h * 0.64f)
                }
                else -> {
                    moveTo(w * 0.2f, h * 0.36f)
                    lineTo(w * 0.5f, h * 0.66f)
                    lineTo(w * 0.8f, h * 0.36f)
                }
            }
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PhoneIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.22f, h * 0.1f),
            size = Size(w * 0.56f, h * 0.8f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = sw),
        )
        drawLine(color, Offset(w * 0.42f, h * 0.76f), Offset(w * 0.58f, h * 0.76f), sw, StrokeCap.Round)
    }
}

@Composable
fun CloseIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.14f
        drawLine(color, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), sw, StrokeCap.Round)
    }
}

@Composable
fun ArrowUpIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.13f
        drawLine(color, Offset(w * 0.5f, h * 0.8f), Offset(w * 0.5f, h * 0.22f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.24f, h * 0.46f)
            lineTo(w * 0.5f, h * 0.2f)
            lineTo(w * 0.76f, h * 0.46f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlusIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.12f
        drawLine(color, Offset(w * 0.5f, h * 0.2f), Offset(w * 0.5f, h * 0.8f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.2f, h * 0.5f), Offset(w * 0.8f, h * 0.5f), sw, StrokeCap.Round)
    }
}

@Composable
fun StopSquareIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        drawRoundRect(
            color = color,
            topLeft = Offset(this.size.width * 0.2f, this.size.height * 0.2f),
            size = Size(this.size.width * 0.6f, this.size.height * 0.6f),
            cornerRadius = CornerRadius(this.size.width * 0.14f),
        )
    }
}

@Composable
fun CopyIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.34f),
            size = Size(w * 0.52f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.1f),
            style = Stroke(sw),
        )
        val back = Path().apply {
            moveTo(w * 0.64f, h * 0.26f)
            lineTo(w * 0.64f, h * 0.18f)
            quadraticTo(w * 0.64f, h * 0.14f, w * 0.58f, h * 0.14f)
            lineTo(w * 0.2f, h * 0.14f)
            quadraticTo(w * 0.14f, h * 0.14f, w * 0.14f, h * 0.2f)
            lineTo(w * 0.14f, h * 0.58f)
            quadraticTo(w * 0.14f, h * 0.64f, w * 0.2f, h * 0.64f)
            lineTo(w * 0.26f, h * 0.64f)
        }
        drawPath(back, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun CheckIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.14f
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.84f, h * 0.26f)
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun FolderIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.3f)
            lineTo(w * 0.14f, h * 0.78f)
            quadraticTo(w * 0.14f, h * 0.84f, w * 0.22f, h * 0.84f)
            lineTo(w * 0.78f, h * 0.84f)
            quadraticTo(w * 0.86f, h * 0.84f, w * 0.86f, h * 0.76f)
            lineTo(w * 0.86f, h * 0.36f)
            quadraticTo(w * 0.86f, h * 0.28f, w * 0.78f, h * 0.28f)
            lineTo(w * 0.48f, h * 0.28f)
            lineTo(w * 0.38f, h * 0.18f)
            lineTo(w * 0.22f, h * 0.18f)
            quadraticTo(w * 0.14f, h * 0.18f, w * 0.14f, h * 0.3f)
            close()
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun MemoryDotIcon(color: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sw = this.size.minDimension * 0.1f
        drawCircle(color, radius = this.size.minDimension * 0.38f, style = Stroke(sw))
        drawCircle(color, radius = this.size.minDimension * 0.13f)
    }
}

@Composable
fun ShieldIcon(color: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.12f)
            lineTo(w * 0.82f, h * 0.25f)
            lineTo(w * 0.82f, h * 0.52f)
            quadraticTo(w * 0.82f, h * 0.76f, w * 0.5f, h * 0.88f)
            quadraticTo(w * 0.18f, h * 0.76f, w * 0.18f, h * 0.52f)
            lineTo(w * 0.18f, h * 0.25f)
            close()
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SettingsGearIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sw = this.size.minDimension * 0.11f
        drawCircle(color, radius = this.size.minDimension * 0.18f, style = Stroke(sw))
        drawCircle(color, radius = this.size.minDimension * 0.38f, style = Stroke(sw))
    }
}

@Composable
fun RefreshIcon(color: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        drawArc(
            color = color,
            startAngle = -55f,
            sweepAngle = 295f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
        val arrow = Path().apply {
            moveTo(w * 0.66f, h * 0.14f)
            lineTo(w * 0.84f, h * 0.28f)
            lineTo(w * 0.66f, h * 0.36f)
        }
        drawPath(arrow, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun BackArrowIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.12f
        drawLine(color, Offset(w * 0.8f, h * 0.5f), Offset(w * 0.22f, h * 0.5f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.46f, h * 0.24f)
            lineTo(w * 0.2f, h * 0.5f)
            lineTo(w * 0.46f, h * 0.76f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun HomeIcon(color: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.48f)
            lineTo(w * 0.5f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.48f)
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.24f, h * 0.82f)
            lineTo(w * 0.76f, h * 0.82f)
            lineTo(w * 0.76f, h * 0.44f)
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun TrashIcon(color: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        drawLine(color, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), sw, StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.26f, h * 0.28f)
            lineTo(w * 0.3f, h * 0.84f)
            lineTo(w * 0.7f, h * 0.84f)
            lineTo(w * 0.74f, h * 0.28f)
        }
        drawPath(body, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun GridAppsIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val box = Size(w * 0.3f, h * 0.3f)
        val r = CornerRadius(w * 0.08f)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.14f), box, r, Stroke(sw))
        drawRoundRect(color, Offset(w * 0.56f, h * 0.14f), box, r, Stroke(sw))
        drawRoundRect(color, Offset(w * 0.14f, h * 0.56f), box, r, Stroke(sw))
        drawRoundRect(color, Offset(w * 0.56f, h * 0.56f), box, r, Stroke(sw))
    }
}

@Composable
fun ClockIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val r = w * 0.38f
        val cx = w * 0.5f
        val cy = h * 0.5f
        drawCircle(color = color, radius = r, center = Offset(cx, cy), style = Stroke(sw))
        drawLine(color, Offset(cx, cy), Offset(cx, cy - r * 0.58f), sw, StrokeCap.Round)
        drawLine(color, Offset(cx, cy), Offset(cx + r * 0.48f, cy + r * 0.18f), sw, StrokeCap.Round)
    }
}

@Composable
fun GlobeIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val r = w * 0.38f
        val cx = w * 0.5f
        val cy = h * 0.5f
        drawCircle(color = color, radius = r, center = Offset(cx, cy), style = Stroke(sw))
        drawOval(
            color = color,
            topLeft = Offset(cx - r * 0.45f, cy - r),
            size = Size(r * 0.9f, r * 2f),
            style = Stroke(sw * 0.85f),
        )
        drawLine(color, Offset(cx - r, cy), Offset(cx + r, cy), sw * 0.85f, StrokeCap.Round)
    }
}

@Composable
fun PlayIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.18f)
            lineTo(w * 0.84f, h * 0.5f)
            lineTo(w * 0.24f, h * 0.82f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
fun ArrowDownIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.13f
        drawLine(color, Offset(w * 0.5f, h * 0.2f), Offset(w * 0.5f, h * 0.78f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.24f, h * 0.54f)
            lineTo(w * 0.5f, h * 0.8f)
            lineTo(w * 0.76f, h * 0.54f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun InboxIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val box = Path().apply {
            moveTo(w * 0.2f, h * 0.2f)
            lineTo(w * 0.8f, h * 0.2f)
            lineTo(w * 0.88f, h * 0.56f)
            lineTo(w * 0.88f, h * 0.78f)
            quadraticTo(w * 0.88f, h * 0.84f, w * 0.8f, h * 0.84f)
            lineTo(w * 0.2f, h * 0.84f)
            quadraticTo(w * 0.12f, h * 0.84f, w * 0.12f, h * 0.78f)
            lineTo(w * 0.12f, h * 0.56f)
            close()
        }
        drawPath(box, color, style = stroke)
        val tray = Path().apply {
            moveTo(w * 0.14f, h * 0.56f)
            lineTo(w * 0.36f, h * 0.56f)
            lineTo(w * 0.42f, h * 0.68f)
            lineTo(w * 0.58f, h * 0.68f)
            lineTo(w * 0.64f, h * 0.56f)
            lineTo(w * 0.86f, h * 0.56f)
        }
        drawPath(tray, color, style = stroke)
    }
}

@Composable
fun ShareIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(w * 0.5f, h * 0.62f), Offset(w * 0.5f, h * 0.16f), sw, StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.3f, h * 0.34f)
            lineTo(w * 0.5f, h * 0.15f)
            lineTo(w * 0.7f, h * 0.34f)
        }
        drawPath(arrow, color, style = stroke)
        val tray = Path().apply {
            moveTo(w * 0.18f, h * 0.54f)
            lineTo(w * 0.18f, h * 0.78f)
            quadraticTo(w * 0.18f, h * 0.85f, w * 0.26f, h * 0.85f)
            lineTo(w * 0.74f, h * 0.85f)
            quadraticTo(w * 0.82f, h * 0.85f, w * 0.82f, h * 0.78f)
            lineTo(w * 0.82f, h * 0.54f)
        }
        drawPath(tray, color, style = stroke)
    }
}

@Composable
fun SearchIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.12f
        drawCircle(
            color = color,
            radius = w * 0.28f,
            center = Offset(w * 0.44f, h * 0.44f),
            style = Stroke(sw),
        )
        drawLine(color, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), sw, StrokeCap.Round)
    }
}

@Composable
fun EditIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val pen = Path().apply {
            moveTo(w * 0.18f, h * 0.82f)
            lineTo(w * 0.24f, h * 0.58f)
            lineTo(w * 0.68f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.32f)
            lineTo(w * 0.42f, h * 0.76f)
            close()
        }
        drawPath(pen, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun MicIcon(color: Color, size: Dp = 17.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.14f),
            size = Size(w * 0.32f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.34f),
            size = Size(w * 0.56f, h * 0.38f),
            style = stroke,
        )
        drawLine(color, Offset(w * 0.5f, h * 0.72f), Offset(w * 0.5f, h * 0.88f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), sw, StrokeCap.Round)
    }
}

@Composable
fun ImageIcon(color: Color, size: Dp = 17.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.18f),
            size = Size(w * 0.72f, h * 0.64f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke,
        )
        drawCircle(color = color, radius = w * 0.07f, center = Offset(w * 0.34f, h * 0.37f))
        val hills = Path().apply {
            moveTo(w * 0.18f, h * 0.74f)
            lineTo(w * 0.44f, h * 0.5f)
            lineTo(w * 0.58f, h * 0.62f)
            lineTo(w * 0.7f, h * 0.48f)
            lineTo(w * 0.84f, h * 0.72f)
        }
        drawPath(hills, color, style = stroke)
    }
}

@Composable
fun CameraIcon(color: Color, size: Dp = 17.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.14f, h * 0.36f)
            quadraticTo(w * 0.14f, h * 0.28f, w * 0.22f, h * 0.28f)
            lineTo(w * 0.33f, h * 0.28f)
            lineTo(w * 0.39f, h * 0.18f)
            lineTo(w * 0.61f, h * 0.18f)
            lineTo(w * 0.67f, h * 0.28f)
            lineTo(w * 0.78f, h * 0.28f)
            quadraticTo(w * 0.86f, h * 0.28f, w * 0.86f, h * 0.36f)
            lineTo(w * 0.86f, h * 0.74f)
            quadraticTo(w * 0.86f, h * 0.82f, w * 0.78f, h * 0.82f)
            lineTo(w * 0.22f, h * 0.82f)
            quadraticTo(w * 0.14f, h * 0.82f, w * 0.14f, h * 0.74f)
            close()
        }
        drawPath(body, color, style = stroke)
        drawCircle(color = color, radius = w * 0.15f, center = Offset(w * 0.5f, h * 0.54f), style = stroke)
    }
}

@Composable
fun SparkleIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val star = Path().apply {
            moveTo(w * 0.5f, h * 0.1f)
            quadraticTo(w * 0.52f, h * 0.48f, w * 0.9f, h * 0.5f)
            quadraticTo(w * 0.52f, h * 0.52f, w * 0.5f, h * 0.9f)
            quadraticTo(w * 0.48f, h * 0.52f, w * 0.1f, h * 0.5f)
            quadraticTo(w * 0.48f, h * 0.48f, w * 0.5f, h * 0.1f)
            close()
        }
        drawPath(star, color)
    }
}

@Composable
fun SpeakerIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.11f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cone = Path().apply {
            moveTo(w * 0.14f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.38f)
            lineTo(w * 0.56f, h * 0.2f)
            lineTo(w * 0.56f, h * 0.8f)
            lineTo(w * 0.34f, h * 0.62f)
            lineTo(w * 0.14f, h * 0.62f)
            close()
        }
        drawPath(cone, color, style = stroke)
        drawArc(
            color = color,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.54f, h * 0.34f),
            size = Size(w * 0.22f, h * 0.32f),
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.6f, h * 0.22f),
            size = Size(w * 0.3f, h * 0.56f),
            style = stroke,
        )
    }
}

@Composable
fun PhoneScreenIcon(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.1f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.22f, h * 0.1f),
            size = Size(w * 0.56f, h * 0.8f),
            cornerRadius = CornerRadius(w * 0.13f),
            style = Stroke(sw),
        )
        // Touch ripple dot inside phone screen
        drawCircle(color = color, radius = w * 0.08f, center = Offset(w * 0.5f, h * 0.45f))
        drawCircle(
            color = color.copy(alpha = 0.45f),
            radius = w * 0.16f,
            center = Offset(w * 0.5f, h * 0.45f),
            style = Stroke(sw * 0.75f),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.42f, h * 0.77f),
            end = Offset(w * 0.58f, h * 0.77f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}
