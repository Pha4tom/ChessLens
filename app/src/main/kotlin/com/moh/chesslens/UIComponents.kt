package com.moh.chesslens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
private val LIGHT_SQUARE = Color(0xFFEBECD0)
private val DARK_SQUARE = Color(0xFF739552)
private val HIGHLIGHT_TINT = Color(0xFFF7E45E).copy(alpha = 0.52f)
private val BEST_ARROW_COLOR = Color(0xFF56B14C).copy(alpha = 0.85f)
private val GRAPH_WHITE_AREA = Color(0xFFE6DAC0)
private val GRAPH_BLACK_AREA = Color(0xFF261E30)
private const val PIECE_FILL_FRACTION = 0.88f
private const val BADGE_SIZE_FRACTION = 0.42f
private const val ARROW_SHAFT_FRACTION = 0.22f
private const val ARROW_HEAD_LENGTH_FRACTION = 0.48f
private const val ARROW_HEAD_WIDTH_FRACTION = 0.44f
private const val ARROW_START_INSET_FRACTION = 0.24f
private const val NUMBER_ANIM_DURATION_MS = 800
private const val SLIDE_ANIM_DURATION_MS = 150
private const val BADGE_POP_INITIAL_SCALE = 0.35f
private const val CLASS_SQUARE_TINT_ALPHA = 0.55f

object ChessLensIcons {
    val Home: ImageVector by lazy {
        ImageVector.Builder(name = "Home", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(10f, 20f); verticalLineTo(14f); horizontalLineTo(14f)
                verticalLineTo(20f); horizontalLineTo(19f); verticalLineTo(12f)
                horizontalLineTo(22f); lineTo(12f, 3f); lineTo(2f, 12f)
                horizontalLineTo(5f); verticalLineTo(20f); close()
            }
        }.build()
    }

    val Games: ImageVector by lazy {
        ImageVector.Builder(name = "Games", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 3f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(3f); close()
                moveTo(13f, 3f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(13f); close()
                moveTo(3f, 13f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(3f); close()
                moveTo(13f, 13f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(13f); close()
            }
        }.build()
    }

    val Review: ImageVector by lazy {
        ImageVector.Builder(name = "Review", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 17.27f); lineTo(18.18f, 21f); lineTo(16.54f, 13.97f)
                lineTo(22f, 9.24f); lineTo(14.81f, 8.63f); lineTo(12f, 2f)
                lineTo(9.19f, 8.63f); lineTo(2f, 9.24f); lineTo(7.46f, 13.97f)
                lineTo(5.82f, 21f); close()
            }
        }.build()
    }

    val Insights: ImageVector by lazy {
        ImageVector.Builder(name = "Insights", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(16f, 6f); lineTo(16f, 8f); lineTo(18.59f, 8f); lineTo(13.5f, 13.09f)
                lineTo(9.5f, 9.09f); lineTo(3f, 15.59f); lineTo(4.41f, 17f)
                lineTo(9.5f, 11.91f); lineTo(13.5f, 15.91f); lineTo(20f, 9.41f)
                verticalLineTo(12f); horizontalLineTo(22f); verticalLineTo(6f); close()
            }
        }.build()
    }

    val Knight: ImageVector by lazy {
        ImageVector.Builder(name = "Knight", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 22f); horizontalLineTo(5f); verticalLineTo(19.5f)
                curveTo(5f, 17.5f, 6.2f, 16f, 8f, 14.8f)
                curveTo(7f, 13.5f, 7f, 11.2f, 8.8f, 9.5f)
                curveTo(9.4f, 6.8f, 11.2f, 4.2f, 14.5f, 2f)
                lineTo(15.2f, 4.3f); curveTo(14.2f, 5.2f, 13.6f, 6f, 13.3f, 6.8f)
                curveTo(15.8f, 6.5f, 18f, 7.8f, 18.8f, 10.2f)
                curveTo(19.5f, 12.2f, 18.6f, 14.2f, 17f, 15.5f)
                curveTo(18.6f, 16.8f, 19.5f, 18.5f, 19.5f, 20.5f)
                close()
            }
        }.build()
    }
}

@Composable
fun ClassificationBadge(
    classification: MoveClassification,
    size: Dp = 26.dp,
    modifier: Modifier = Modifier
) {
    val bg = classification.color
    val fg = classification.onColor

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        when (classification) {
            MoveClassification.BRILLIANT -> ExclamationGlyph(fg, size, doubleMark = true)
            MoveClassification.GREAT -> ExclamationGlyph(fg, size, doubleMark = false)
            MoveClassification.BEST -> StarGlyph(fg, size)
            MoveClassification.EXCELLENT -> ThumbsUpGlyph(fg, size)
            MoveClassification.GOOD -> CheckGlyph(fg, size)
            MoveClassification.MISS -> CrossGlyph(fg, size)
            MoveClassification.BOOK -> BookGlyph(fg, size)
            else -> DoubleMarkGlyph(classification.symbol, fg, size)
        }
    }
}

@Composable
private fun ExclamationGlyph(color: Color, size: Dp, doubleMark: Boolean) {
    Canvas(modifier = Modifier.size(size * 0.62f)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * if (doubleMark) 0.16f else 0.21f
        val xs = if (doubleMark) listOf(w * 0.34f, w * 0.66f) else listOf(w * 0.50f)
        for (x in xs) {
            drawLine(
                color = color,
                start = Offset(x, h * 0.12f),
                end = Offset(x, h * 0.58f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = color,
                radius = stroke * 0.56f,
                center = Offset(x, h * 0.84f)
            )
        }
    }
}

@Composable
private fun ThumbsUpGlyph(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size * 0.58f)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.08f, h * 0.44f),
            size = androidx.compose.ui.geometry.Size(w * 0.22f, h * 0.46f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
        )
        val fist = Path().apply {
            moveTo(w * 0.36f, h * 0.46f)
            lineTo(w * 0.52f, h * 0.14f)
            cubicTo(w * 0.56f, h * 0.07f, w * 0.67f, h * 0.09f, w * 0.66f, h * 0.20f)
            lineTo(w * 0.63f, h * 0.40f)
            lineTo(w * 0.85f, h * 0.40f)
            cubicTo(w * 0.94f, h * 0.40f, w * 0.97f, h * 0.48f, w * 0.95f, h * 0.56f)
            lineTo(w * 0.88f, h * 0.82f)
            cubicTo(w * 0.86f, h * 0.88f, w * 0.81f, h * 0.90f, w * 0.74f, h * 0.90f)
            lineTo(w * 0.36f, h * 0.90f)
            close()
        }
        drawPath(fist, color)
    }
}

@Composable
private fun DoubleMarkGlyph(symbol: String, color: Color, size: Dp) {
    val fontSize = when (symbol.length) {
        1 -> size.value * 0.60f
        2 -> size.value * 0.46f
        else -> size.value * 0.38f
    }
    Text(
        text = symbol,
        color = color,
        fontSize = fontSize.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = (-0.6).sp,
        textAlign = TextAlign.Center,
        maxLines = 1
    )
}

@Composable
private fun StarGlyph(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size * 0.62f)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val outer = min(w, h) * 0.50f
        val inner = outer * 0.42f
        val path = Path()
        for (i in 0 until 10) {
            val angle = (-90f + i * 36f) * PI / 180.0
            val r = if (i % 2 == 0) outer else inner
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}

@Composable
private fun CheckGlyph(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size * 0.62f)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.13f, h * 0.54f)
            lineTo(w * 0.40f, h * 0.80f)
            lineTo(w * 0.88f, h * 0.22f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.17f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun CrossGlyph(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size * 0.58f)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.16f
        drawLine(color, Offset(w * 0.20f, h * 0.20f), Offset(w * 0.80f, h * 0.80f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.80f, h * 0.20f), Offset(w * 0.20f, h * 0.80f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun BookGlyph(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size * 0.62f)) {
        val w = this.size.width
        val h = this.size.height
        val page = Path().apply {
            moveTo(w * 0.50f, h * 0.20f)
            cubicTo(w * 0.32f, h * 0.14f, w * 0.16f, h * 0.20f, w * 0.08f, h * 0.28f)
            lineTo(w * 0.08f, h * 0.84f)
            cubicTo(w * 0.18f, h * 0.76f, w * 0.34f, h * 0.76f, w * 0.50f, h * 0.84f)
            cubicTo(w * 0.66f, h * 0.76f, w * 0.82f, h * 0.76f, w * 0.92f, h * 0.84f)
            lineTo(w * 0.92f, h * 0.28f)
            cubicTo(w * 0.84f, h * 0.20f, w * 0.68f, h * 0.14f, w * 0.50f, h * 0.20f)
            close()
        }
        drawPath(page, color)
        drawLine(
            Color.Black.copy(alpha = 0.35f),
            Offset(w * 0.50f, h * 0.20f),
            Offset(w * 0.50f, h * 0.84f),
            strokeWidth = w * 0.06f,
            cap = StrokeCap.Round
        )
    }
}

private fun Color.lighten(amount: Float): Color = Color(
    red = (red + (1f - red) * amount).coerceIn(0f, 1f),
    green = (green + (1f - green) * amount).coerceIn(0f, 1f),
    blue = (blue + (1f - blue) * amount).coerceIn(0f, 1f),
    alpha = alpha
)

@Composable
fun AnimatedNumberText(
    target: Float,
    modifier: Modifier = Modifier,
    format: (Float) -> String = { "%.1f".format(it) },
    color: Color = ChessLensTheme.TextPrimary,
    fontSize: Int = 24,
    fontWeight: FontWeight = FontWeight.Bold
) {
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(NUMBER_ANIM_DURATION_MS),
        label = "number_anim"
    )
    Text(format(animated), modifier = modifier, color = color, fontSize = fontSize.sp, fontWeight = fontWeight)
}

@Composable
fun EvalGraph(
    points: List<EvalPoint>,
    errorMarkers: List<Pair<Int, Color>> = emptyList(),
    moveDots: List<Pair<Int, Color>> = emptyList(),
    modifier: Modifier = Modifier,
    height: Dp = 145.dp
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ChessLensTheme.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ChessLensTheme.Outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(height)) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                drawRoundRect(
                    color = ChessLensTheme.Background,
                    topLeft = Offset(0f, 0f),
                    size = size,
                    cornerRadius = CornerRadius(10f, 10f)
                )

                if (points.isEmpty()) return@Canvas

                val maxIndex = max(1, points.size - 1)
                val coords = points.mapIndexed { idx, pt ->
                    val x = (idx.toFloat() / maxIndex) * w
                    val clamped = EvalGraphUtils.clampForGraph(pt.evalCp) / 500f
                    val y = midY - (clamped * (h * 0.44f))
                    Offset(x, y.coerceIn(4f, h - 4f))
                }

                val whiteArea = Path().apply {
                    moveTo(0f, midY)
                    coords.forEach { o -> lineTo(o.x, if (o.y <= midY) o.y else midY) }
                    lineTo(w, midY)
                    close()
                }
                drawPath(whiteArea, GRAPH_WHITE_AREA)

                val blackArea = Path().apply {
                    moveTo(0f, midY)
                    coords.forEach { o -> lineTo(o.x, if (o.y >= midY) o.y else midY) }
                    lineTo(w, midY)
                    close()
                }
                drawPath(blackArea, GRAPH_BLACK_AREA)

                drawLine(
                    color = ChessLensTheme.Outline,
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                )

                val linePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    coords.drop(1).forEach { o -> lineTo(o.x, o.y) }
                }
                drawPath(
                    linePath,
                    ChessLensTheme.Purple,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val dotsByPly = moveDots.toMap()
                val errByPly = errorMarkers.toMap()
                coords.forEachIndexed { idx, o ->
                    val ply = points[idx].ply
                    val errColor = errByPly[ply]
                    if (errColor != null) {
                        drawCircle(Color.White, radius = 5.8f, center = o, style = Stroke(width = 1.6f))
                        drawCircle(errColor, radius = 4.4f, center = o)
                    } else {
                        val dotColor = dotsByPly[ply]
                        if (dotColor != null && ply > 0) {
                            drawCircle(Color.White.copy(alpha = 0.85f), radius = 2.8f, center = o)
                            drawCircle(dotColor, radius = 2.0f, center = o)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccuracyReportHeader(
    whiteName: String,
    whiteAccuracy: Double,
    whiteAcpl: Double,
    blackName: String,
    blackAccuracy: Double,
    blackAcpl: Double,
    whiteGameRating: Int? = null,
    blackGameRating: Int? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(
                    whiteName,
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFFF3F4F6))
                            .border(0.8.dp, ChessLensTheme.Outline, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("White", color = ChessLensTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    blackName,
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Black", color = ChessLensTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(5.dp))
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFF1F232B))
                            .border(0.8.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = ChessLensTheme.SurfaceVariant, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedNumberText(
                        target = whiteAccuracy.toFloat(),
                        format = { "%.1f".format(it) },
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 24
                    )
                }
            }
            Text(
                "Accuracy",
                color = ChessLensTheme.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
            Surface(color = ChessLensTheme.SurfaceVariant, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedNumberText(
                        target = blackAccuracy.toFloat(),
                        format = { "%.1f".format(it) },
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 24
                    )
                }
            }
        }
    }
}

@Composable
fun ClassificationBreakdownTable(
    whiteCounts: Map<MoveClassification, Int>,
    blackCounts: Map<MoveClassification, Int>,
    whiteGameRating: Int? = null,
    blackGameRating: Int? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MoveClassification.reportOrder.forEach { cls ->
            val wCount = whiteCounts[cls] ?: 0
            val bCount = blackCounts[cls] ?: 0
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = wCount.toString(),
                    color = if (wCount > 0) cls.color else ChessLensTheme.TextSecondary.copy(alpha = 0.45f),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier.weight(1.9f),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.width(126.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        ClassificationBadge(classification = cls, size = 26.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            cls.label,
                            color = ChessLensTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = bCount.toString(),
                    color = if (bCount > 0) cls.color else ChessLensTheme.TextSecondary.copy(alpha = 0.45f),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (whiteGameRating != null || blackGameRating != null) {
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(ChessLensTheme.Outline.copy(alpha = 0.6f)))
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    whiteGameRating?.toString() ?: "—",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Game Rating",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1.8f)
                )
                Text(
                    blackGameRating?.toString() ?: "—",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun MoveBadge(
    classification: MoveClassification,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = classification.color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, classification.color.copy(alpha = 0.85f))
    ) {
        Row(
            modifier = Modifier.padding(start = 3.dp, end = 7.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClassificationBadge(classification = classification, size = 18.dp)
            Spacer(Modifier.width(5.dp))
            Text(
                text = classification.label,
                color = classification.color,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun RatingProgressCard(
    currentRating: Int,
    targetRating: Int = 2400,
    modifier: Modifier = Modifier
) {
    val mid1 = currentRating + (targetRating - currentRating) / 3
    val mid2 = currentRating + (targetRating - currentRating) * 2 / 3

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ChessLensTheme.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ChessLensTheme.Outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(75.dp)) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(0f, h * 0.85f)
                    cubicTo(w * 0.25f, h * 0.72f, w * 0.55f, h * 0.45f, w, h * 0.12f)
                }
                drawPath(path, ChessLensTheme.Gold, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(currentRating.toString(), color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Today", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
                Text(
                    mid1.toString(),
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Text(
                    mid2.toString(),
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(targetRating.toString(), color = ChessLensTheme.Gold, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    Text("Goal", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun ChessBoard(
    fen: String = START_FEN,
    lastMoveUci: String? = null,
    bestMoveUci: String? = null,
    classification: MoveClassification? = null,
    flipped: Boolean = false,
    selectedSquare: String? = null,
    onSquareClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val boardMatrix = remember(fen) { parseFenToBoard(fen) }
    val fromSq = lastMoveUci?.take(2)?.lowercase()
    val toSq = lastMoveUci?.drop(2)?.take(2)?.lowercase()
    val moveProgress = remember { Animatable(1f) }
    val badgeScale = remember { Animatable(1f) }
    LaunchedEffect(fen, lastMoveUci) {
        if (lastMoveUci != null && lastMoveUci.length >= 4) {
            moveProgress.snapTo(0f)
            moveProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(SLIDE_ANIM_DURATION_MS, easing = FastOutSlowInEasing)
            )
        } else {
            moveProgress.snapTo(1f)
        }
    }
    LaunchedEffect(fen, lastMoveUci, classification) {
        if (classification != null && classification != MoveClassification.UNANALYZED) {
            badgeScale.snapTo(BADGE_POP_INITIAL_SCALE)
            badgeScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        } else {
            badgeScale.snapTo(1f)
        }
    }
    val showBestArrow = !bestMoveUci.isNullOrBlank() &&
        bestMoveUci.length >= 4 &&
        !bestMoveUci.take(4).equals(lastMoveUci?.take(4), ignoreCase = true) &&
        classification != MoveClassification.BOOK &&
        classification != MoveClassification.UNANALYZED

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, ChessLensTheme.Outline, RoundedCornerShape(12.dp))
    ) {
        val squareSize = maxWidth / 8f

        Column(modifier = Modifier.fillMaxSize()) {
            for (row in 0 until 8) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    for (col in 0 until 8) {
                        val actualRow = if (flipped) 7 - row else row
                        val actualCol = if (flipped) 7 - col else col
                        val fileChar = ('a' + actualCol)
                        val rankNum = 8 - actualRow
                        val squareName = "$fileChar$rankNum"
                        val isLight = (actualRow + actualCol) % 2 == 0
                        val baseColor = if (isLight) LIGHT_SQUARE else DARK_SQUARE
                        val coordColor = if (isLight) DARK_SQUARE else LIGHT_SQUARE
                        val squareColor = when {
                            squareName == toSq && classification != null && classification != MoveClassification.UNANALYZED ->
                                classification.color.copy(alpha = CLASS_SQUARE_TINT_ALPHA).compositeOver(baseColor)
                            squareName == fromSq || squareName == toSq ->
                                HIGHLIGHT_TINT.compositeOver(baseColor)
                            else -> baseColor
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(squareColor)
                                .then(
                                    if (onSquareClick != null) Modifier.clickable { onSquareClick(squareName) }
                                    else Modifier
                                )
                                .then(
                                    if (selectedSquare == squareName) Modifier.border(3.dp, ChessLensTheme.Gold)
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            val piece = boardMatrix[actualRow][actualCol]
                            val isSlidingDest = squareName == toSq && moveProgress.value < 1f && fromSq != null
                            if (piece != null && !isSlidingDest) {
                                val resId = pieceDrawableRes(piece)
                                if (resId != 0) {
                                    Image(
                                        painter = painterResource(resId),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(PIECE_FILL_FRACTION)
                                    )
                                }
                            }
                            if (col == 0) {
                                Text(
                                    text = rankNum.toString(),
                                    color = coordColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(start = 2.dp, top = 1.dp)
                                )
                            }
                            if (row == 7) {
                                Text(
                                    text = fileChar.toString(),
                                    color = coordColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 2.dp, bottom = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (fromSq != null && toSq != null && moveProgress.value < 1f) {
            val startCell = uciToSquareCenter(fromSq, flipped)
            val endCell = uciToSquareCenter(toSq, flipped)
            val movingPiece = boardMatrix.getOrNull(
                if (flipped) 7 - (endCell?.second ?: 0) else (endCell?.second ?: 0)
            )?.getOrNull(
                if (flipped) 7 - (endCell?.first ?: 0) else (endCell?.first ?: 0)
            )
            if (startCell != null && endCell != null && movingPiece != null) {
                val resId = pieceDrawableRes(movingPiece)
                if (resId != 0) {
                    val t = moveProgress.value
                    val drawCol = startCell.first + (endCell.first - startCell.first) * t
                    val drawRow = startCell.second + (endCell.second - startCell.second) * t
                    Box(
                        modifier = Modifier
                            .size(squareSize)
                            .offset {
                                IntOffset(
                                    (drawCol * squareSize.toPx()).roundToInt(),
                                    (drawRow * squareSize.toPx()).roundToInt()
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(resId),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(PIECE_FILL_FRACTION)
                        )
                    }
                }
            }
        }

        if (showBestArrow) {
            val start = uciToSquareCenter(bestMoveUci!!.substring(0, 2), flipped)
            val end = uciToSquareCenter(bestMoveUci.substring(2, 4), flipped)
            if (start != null && end != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cellPx = size.width / 8f
                    val rawStart = Offset((start.first + 0.5f) * cellPx, (start.second + 0.5f) * cellPx)
                    val tip = Offset((end.first + 0.5f) * cellPx, (end.second + 0.5f) * cellPx)
                    val angle = atan2(tip.y - rawStart.y, tip.x - rawStart.x)
                    val inset = cellPx * ARROW_START_INSET_FRACTION
                    val shaftStart = Offset(
                        rawStart.x + cos(angle) * inset,
                        rawStart.y + sin(angle) * inset
                    )
                    val headLen = cellPx * ARROW_HEAD_LENGTH_FRACTION
                    val headHalfW = cellPx * ARROW_HEAD_WIDTH_FRACTION * 0.5f
                    val shaftEnd = Offset(
                        tip.x - cos(angle) * (headLen * 0.85f),
                        tip.y - sin(angle) * (headLen * 0.85f)
                    )
                    val baseCenter = Offset(
                        tip.x - cos(angle) * headLen,
                        tip.y - sin(angle) * headLen
                    )
                    val perpX = -sin(angle)
                    val perpY = cos(angle)
                    val headPath = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(baseCenter.x + perpX * headHalfW, baseCenter.y + perpY * headHalfW)
                        lineTo(baseCenter.x - perpX * headHalfW, baseCenter.y - perpY * headHalfW)
                        close()
                    }
                    drawLine(
                        color = BEST_ARROW_COLOR,
                        start = shaftStart,
                        end = shaftEnd,
                        strokeWidth = cellPx * ARROW_SHAFT_FRACTION,
                        cap = StrokeCap.Round
                    )
                    drawPath(headPath, BEST_ARROW_COLOR)
                }
            }
        }

        if (classification != null && classification != MoveClassification.UNANALYZED && toSq != null) {
            val target = uciToSquareCenter(toSq, flipped)
            if (target != null) {
                val badgeSize = squareSize * BADGE_SIZE_FRACTION
                val xOffset = squareSize * (target.first + 1f) - badgeSize * 0.78f
                val yOffset = squareSize * target.second - badgeSize * 0.22f
                ClassificationBadge(
                    classification = classification,
                    size = badgeSize,
                    modifier = Modifier
                        .offset(
                            x = xOffset.coerceIn(0.dp, maxWidth - badgeSize),
                            y = yOffset.coerceIn(0.dp, maxHeight - badgeSize)
                        )
                        .graphicsLayer(
                            scaleX = badgeScale.value,
                            scaleY = badgeScale.value
                        )
                )
            }
        }
    }
}

private fun parseFenToBoard(fen: String): Array<Array<Char?>> {
    val rows = Array(8) { arrayOfNulls<Char>(8) }
    val placement = fen.substringBefore(' ')
    val rankStrings = placement.split('/')
    for (r in 0 until minOf(8, rankStrings.size)) {
        var c = 0
        for (ch in rankStrings[r]) {
            if (ch.isDigit()) c += ch.digitToInt()
            else if (c < 8) {
                rows[r][c] = ch
                c++
            }
        }
    }
    return rows
}

private fun uciToSquareCenter(sq: String, flipped: Boolean): Pair<Int, Int>? {
    if (sq.length < 2) return null
    val file = sq[0].lowercaseChar() - 'a'
    val rank = sq[1].digitToIntOrNull() ?: return null
    if (file !in 0..7 || rank !in 1..8) return null
    val row = 8 - rank
    val displayRow = if (flipped) 7 - row else row
    val displayCol = if (flipped) 7 - file else file
    return displayCol to displayRow
}

private fun pieceDrawableRes(piece: Char): Int = when (piece) {
    'K' -> R.drawable.piece_wk
    'Q' -> R.drawable.piece_wq
    'R' -> R.drawable.piece_wr
    'B' -> R.drawable.piece_wb
    'N' -> R.drawable.piece_wn
    'P' -> R.drawable.piece_wp
    'k' -> R.drawable.piece_bk
    'q' -> R.drawable.piece_bq
    'r' -> R.drawable.piece_br
    'b' -> R.drawable.piece_bb
    'n' -> R.drawable.piece_bn
    'p' -> R.drawable.piece_bp
    else -> 0
}

private const val EVAL_BAR_MAX_CP = 600f
private const val EVAL_BAR_ANIM_MS = 280
private val EVAL_BAR_WHITE = Color(0xFFEDEEF0)
private val EVAL_BAR_BLACK = Color(0xFF2B2D35)

@Composable
fun EvalBar(
    evalCpWhite: Int,
    mateInWhite: Int? = null,
    flipped: Boolean = false,
    modifier: Modifier = Modifier
) {
    val rawWhiteFraction = when {
        mateInWhite != null && mateInWhite > 0 -> 1f
        mateInWhite != null && mateInWhite < 0 -> 0f
        else -> (0.5f + (evalCpWhite.coerceIn(-EVAL_BAR_MAX_CP.toInt(), EVAL_BAR_MAX_CP.toInt()) / (2f * EVAL_BAR_MAX_CP)))
            .coerceIn(0.04f, 0.96f)
    }
    val whiteFraction by animateFloatAsState(
        targetValue = rawWhiteFraction,
        animationSpec = tween(EVAL_BAR_ANIM_MS),
        label = "eval_bar"
    )
    val labelText = when {
        mateInWhite != null -> "M${kotlin.math.abs(mateInWhite)}"
        else -> {
            val pawns = kotlin.math.abs(evalCpWhite) / 100.0
            if (pawns >= 10.0) "%.0f".format(pawns) else "%.1f".format(pawns)
        }
    }
    val whiteOnBottom = !flipped
    val whiteWinning = if (mateInWhite != null) mateInWhite > 0 else evalCpWhite >= 0

    BoxWithConstraints(
        modifier = modifier
            .width(22.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(EVAL_BAR_BLACK)
            .border(1.dp, ChessLensTheme.Outline, RoundedCornerShape(6.dp))
    ) {
        val whiteHeight = maxHeight * whiteFraction
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(whiteHeight)
                .align(if (whiteOnBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .background(EVAL_BAR_WHITE)
        )
        Text(
            text = labelText,
            color = if (whiteWinning) Color(0xFF1F232B) else Color(0xFFF3F4F6),
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            modifier = Modifier
                .align(if (whiteWinning == whiteOnBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .padding(vertical = 3.dp)
        )
    }
}