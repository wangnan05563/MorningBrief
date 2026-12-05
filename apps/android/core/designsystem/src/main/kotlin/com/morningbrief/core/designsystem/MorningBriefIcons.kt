package com.morningbrief.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 统一 24dp 线性图标：2dp 描边、无外部图标依赖。
 * 组件只传 [MBVector] 与颜色；避免不同页面混用 emoji/glyph 造成视觉漂移（T06542）。
 */
enum class MBVector {
    Play, Pause, Next, Previous, Sun, Refresh, Person, Search, Back, More, Close,
    Download, Heart, Comment, Queue, Chevron, ChevronDown, Reorder, Reader, Headphones,
    Clock, Book, Chart, Grid, Star,
    Check, Plus, Settings,
}

object MBIcon {
    val Play = MBVector.Play
    val Pause = MBVector.Pause
    val Next = MBVector.Next
    val Previous = MBVector.Previous
    val Sun = MBVector.Sun
    val Refresh = MBVector.Refresh
    val Person = MBVector.Person
    val Search = MBVector.Search
    val Back = MBVector.Back
    val More = MBVector.More
    val Close = MBVector.Close
    val Download = MBVector.Download
    val Heart = MBVector.Heart
    val Comment = MBVector.Comment
    val Queue = MBVector.Queue
    val Chevron = MBVector.Chevron
    val ChevronDown = MBVector.ChevronDown
    val Reorder = MBVector.Reorder
    val Reader = MBVector.Reader
    val Headphones = MBVector.Headphones
    val Clock = MBVector.Clock
    val Book = MBVector.Book
    val Chart = MBVector.Chart
    val Grid = MBVector.Grid
    val Star = MBVector.Star
    val Check = MBVector.Check
    val Plus = MBVector.Plus
    val Settings = MBVector.Settings
}

@Composable
fun MBIconVector(
    icon: MBVector,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = MorningBriefDimensions.icon,
    contentDescription: String? = null,
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Canvas(modifier = modifier.size(size).then(semanticsModifier)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 2.dp.toPx()
        val thin = 1.6.dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = stroke) {
            drawLine(color, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), width, StrokeCap.Round)
        }
        when (icon) {
            MBVector.Play -> {
                val path = Path().apply {
                    moveTo(w * 0.32f, h * 0.26f)
                    lineTo(w * 0.78f, h * 0.5f)
                    lineTo(w * 0.32f, h * 0.74f)
                    close()
                }
                drawPath(path, color)
            }
            MBVector.Pause -> {
                drawRoundRect(color, Offset(w * 0.3f, h * 0.28f), Size(w * 0.12f, h * 0.44f), CornerRadius(2.dp.toPx()))
                drawRoundRect(color, Offset(w * 0.58f, h * 0.28f), Size(w * 0.12f, h * 0.44f), CornerRadius(2.dp.toPx()))
            }
            MBVector.Next -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.28f)
                    lineTo(w * 0.64f, h * 0.5f)
                    lineTo(w * 0.24f, h * 0.72f)
                    close()
                }
                drawPath(path, color)
                line(0.76f, 0.28f, 0.76f, 0.72f)
            }
            MBVector.Sun -> {
                drawCircle(color, w * 0.18f, Offset(w * 0.5f, h * 0.5f), style = Stroke(stroke * 0.8f))
                for (i in 0 until 8) {
                    val angle = (PI / 4) * i
                    val r1 = w * 0.3f
                    val r2 = w * 0.44f
                    line(
                        0.5f + (cos(angle) * r1 / w).toFloat(),
                        0.5f + (sin(angle) * r1 / h).toFloat(),
                        0.5f + (cos(angle) * r2 / w).toFloat(),
                        0.5f + (sin(angle) * r2 / h).toFloat(),
                        thin,
                    )
                }
            }
            MBVector.Refresh -> {
                drawArc(color, -40f, 285f, false, Offset(w * 0.18f, h * 0.18f), Size(w * 0.64f, h * 0.64f), style = Stroke(stroke))
                line(0.7f, 0.12f, 0.7f, 0.35f)
                line(0.7f, 0.35f, 0.47f, 0.35f, thin)
            }
            MBVector.Person -> {
                drawCircle(color, w * 0.13f, Offset(w * 0.5f, h * 0.32f), style = Stroke(stroke))
                drawArc(
                    color,
                    180f,
                    180f,
                    false,
                    Offset(w * 0.22f, h * 0.5f),
                    Size(w * 0.56f, h * 0.36f),
                    style = Stroke(stroke),
                )
            }
            MBVector.Search -> {
                drawCircle(color, w * 0.22f, Offset(w * 0.44f, h * 0.44f), style = Stroke(stroke))
                line(0.6f, 0.6f, 0.8f, 0.8f)
            }
            MBVector.Back -> {
                line(0.7f, 0.18f, 0.3f, 0.5f)
                line(0.3f, 0.5f, 0.7f, 0.82f)
            }
            MBVector.More -> {
                drawCircle(color, w * 0.055f, Offset(w * 0.28f, h * 0.5f))
                drawCircle(color, w * 0.055f, Offset(w * 0.5f, h * 0.5f))
                drawCircle(color, w * 0.055f, Offset(w * 0.72f, h * 0.5f))
            }
            MBVector.Close -> {
                line(0.25f, 0.25f, 0.75f, 0.75f)
                line(0.75f, 0.25f, 0.25f, 0.75f)
            }
            MBVector.Download -> {
                line(0.5f, 0.2f, 0.5f, 0.62f)
                line(0.5f, 0.62f, 0.3f, 0.45f, thin)
                line(0.5f, 0.62f, 0.7f, 0.45f, thin)
                line(0.25f, 0.78f, 0.75f, 0.78f)
            }
            MBVector.Heart -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.78f)
                    cubicTo(w * 0.1f, h * 0.54f, w * 0.18f, h * 0.2f, w * 0.5f, h * 0.36f)
                    cubicTo(w * 0.82f, h * 0.2f, w * 0.9f, h * 0.54f, w * 0.5f, h * 0.78f)
                }
                drawPath(path, color)
            }
            MBVector.Comment -> {
                drawRoundRect(
                    color,
                    Offset(w * 0.18f, h * 0.22f),
                    Size(w * 0.64f, h * 0.48f),
                    CornerRadius(4.dp.toPx()),
                    style = Stroke(stroke),
                )
                line(0.34f, 0.7f, 0.34f, 0.84f, thin)
                line(0.34f, 0.84f, 0.52f, 0.7f, thin)
            }
            MBVector.Queue -> {
                line(0.2f, 0.27f, 0.65f, 0.27f, thin)
                line(0.2f, 0.5f, 0.65f, 0.5f, thin)
                line(0.2f, 0.73f, 0.5f, 0.73f, thin)
                line(0.75f, 0.58f, 0.75f, 0.86f, thin)
                line(0.75f, 0.58f, 0.88f, 0.5f, thin)
            }
            MBVector.Previous -> {
                val path = Path().apply {
                    moveTo(w * 0.76f, h * 0.28f)
                    lineTo(w * 0.36f, h * 0.5f)
                    lineTo(w * 0.76f, h * 0.72f)
                    close()
                }
                drawPath(path, color)
                line(0.24f, 0.28f, 0.24f, 0.72f)
            }
            MBVector.ChevronDown -> {
                line(0.22f, 0.38f, 0.5f, 0.66f)
                line(0.5f, 0.66f, 0.78f, 0.38f)
            }
            MBVector.Reorder -> {
                line(0.2f, 0.3f, 0.8f, 0.3f, thin)
                line(0.2f, 0.5f, 0.8f, 0.5f, thin)
                line(0.2f, 0.7f, 0.8f, 0.7f, thin)
                drawCircle(color, w * 0.035f, Offset(w * 0.1f, h * 0.3f))
                drawCircle(color, w * 0.035f, Offset(w * 0.1f, h * 0.5f))
                drawCircle(color, w * 0.035f, Offset(w * 0.1f, h * 0.7f))
            }
            MBVector.Reader -> {
                line(0.24f, 0.24f, 0.76f, 0.24f, thin)
                line(0.24f, 0.42f, 0.76f, 0.42f, thin)
                line(0.24f, 0.6f, 0.62f, 0.6f, thin)
                line(0.24f, 0.78f, 0.5f, 0.78f, thin)
            }
            MBVector.Headphones -> {
                drawArc(
                    color,
                    180f,
                    180f,
                    false,
                    Offset(w * 0.18f, h * 0.18f),
                    Size(w * 0.64f, h * 0.64f),
                    style = Stroke(stroke),
                )
                drawRoundRect(
                    color,
                    Offset(w * 0.2f, h * 0.48f),
                    Size(w * 0.12f, h * 0.28f),
                    CornerRadius(2.dp.toPx()),
                    style = Stroke(thin),
                )
                drawRoundRect(
                    color,
                    Offset(w * 0.68f, h * 0.48f),
                    Size(w * 0.12f, h * 0.28f),
                    CornerRadius(2.dp.toPx()),
                    style = Stroke(thin),
                )
            }
            MBVector.Chevron -> {
                line(0.2f, 0.5f, 0.8f, 0.5f)
                line(0.8f, 0.5f, 0.62f, 0.32f, thin)
                line(0.8f, 0.5f, 0.62f, 0.68f, thin)
            }
            MBVector.Clock -> {
                drawCircle(color, w * 0.32f, Offset(w * 0.5f, h * 0.5f), style = Stroke(stroke))
                line(0.5f, 0.5f, 0.5f, 0.27f, thin)
                line(0.5f, 0.5f, 0.69f, 0.62f, thin)
            }
            MBVector.Book -> {
                line(0.3f, 0.2f, 0.3f, 0.8f)
                line(0.3f, 0.2f, 0.78f, 0.2f)
                line(0.78f, 0.2f, 0.78f, 0.8f)
                line(0.3f, 0.8f, 0.78f, 0.8f)
                line(0.45f, 0.4f, 0.68f, 0.4f, thin)
            }
            MBVector.Chart -> {
                line(0.24f, 0.3f, 0.24f, 0.82f)
                line(0.5f, 0.2f, 0.5f, 0.82f)
                line(0.76f, 0.45f, 0.76f, 0.82f)
            }
            MBVector.Grid -> {
                drawRect(color, Offset(w * 0.2f, h * 0.2f), Size(w * 0.25f, h * 0.25f), style = Stroke(thin))
                drawRect(color, Offset(w * 0.55f, h * 0.2f), Size(w * 0.25f, h * 0.25f), style = Stroke(thin))
                drawRect(color, Offset(w * 0.2f, h * 0.55f), Size(w * 0.25f, h * 0.25f), style = Stroke(thin))
                drawRect(color, Offset(w * 0.55f, h * 0.55f), Size(w * 0.25f, h * 0.25f), style = Stroke(thin))
            }
            MBVector.Star -> {
                val path = Path()
                val cx = w * 0.5f
                val cy = h * 0.5f
                val outer = w * 0.38f
                val inner = w * 0.18f
                for (i in 0 until 10) {
                    val angle = -PI / 2 + i * PI / 5
                    val r = if (i % 2 == 0) outer else inner
                    val x = cx + cos(angle) * r
                    val y = cy + sin(angle) * r
                    if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
                }
                path.close()
                drawPath(path, color, style = Stroke(stroke))
            }
            MBVector.Check -> {
                line(0.24f, 0.52f, 0.43f, 0.7f)
                line(0.43f, 0.7f, 0.78f, 0.3f)
            }
            MBVector.Plus -> {
                line(0.5f, 0.2f, 0.5f, 0.8f)
                line(0.2f, 0.5f, 0.8f, 0.5f)
            }
            MBVector.Settings -> {
                drawCircle(color, w * 0.18f, Offset(w * 0.5f, h * 0.5f), style = Stroke(stroke))
                drawCircle(color, w * 0.36f, Offset(w * 0.5f, h * 0.5f), style = Stroke(thin))
                for (i in 0 until 4) {
                    val angle = (PI / 2) * i
                    val r1 = w * 0.36f
                    val r2 = w * 0.44f
                    line(
                        0.5f + (cos(angle) * r1 / w).toFloat(),
                        0.5f + (sin(angle) * r1 / h).toFloat(),
                        0.5f + (cos(angle) * r2 / w).toFloat(),
                        0.5f + (sin(angle) * r2 / h).toFloat(),
                        thin,
                    )
                }
            }
        }
    }
}

@Composable
fun MBIconButton(
    icon: MBVector,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    color: Color = LocalMorningBriefColors.current.textPrimary,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MBIconVector(icon = icon, color = color, contentDescription = contentDescription)
    }
}
