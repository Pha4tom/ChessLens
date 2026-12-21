package com.moh.chesslens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

object ChessLensIcons {
    val Home: ImageVector by lazy {
        ImageVector.Builder(
            name = "Home", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(10f, 20f); verticalLineTo(14f); horizontalLineTo(14f)
                verticalLineTo(20f); horizontalLineTo(19f); verticalLineTo(12f)
                horizontalLineTo(22f); lineTo(12f, 3f); lineTo(2f, 12f)
                horizontalLineTo(5f); verticalLineTo(20f); close()
            }
        }.build()
    }

    val Games: ImageVector by lazy {
        ImageVector.Builder(
            name = "Games", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 3f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(3f); close()
                moveTo(13f, 3f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(13f); close()
                moveTo(3f, 13f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(3f); close()
                moveTo(13f, 13f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(13f); close()
            }
        }.build()
    }

    val Review: ImageVector by lazy {
        ImageVector.Builder(
            name = "Review", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 17.27f); lineTo(18.18f, 21f); lineTo(16.54f, 13.97f)
                lineTo(22f, 9.24f); lineTo(14.81f, 8.63f); lineTo(12f, 2f)
                lineTo(9.19f, 8.63f); lineTo(2f, 9.24f); lineTo(7.46f, 13.97f)
                lineTo(5.82f, 21f); close()
            }
        }.build()
    }

    val Insights: ImageVector by lazy {
        ImageVector.Builder(
            name = "Insights", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(16f, 6f); lineTo(16f, 8f); lineTo(18.59f, 8f); lineTo(13.5f, 13.09f)
                lineTo(9.5f, 9.09f); lineTo(3f, 15.59f); lineTo(4.41f, 17f)
                lineTo(9.5f, 11.91f); lineTo(13.5f, 15.91f); lineTo(20f, 9.41f)
                verticalLineTo(12f); horizontalLineTo(22f); verticalLineTo(6f); close()
            }
        }.build()
    }

    val Knight: ImageVector by lazy {
        ImageVector.Builder(
            name = "Knight", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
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
        animationSpec = tween(durationMillis = 800),
        label = "number_anim"
    )
    Text(
        text = format(animated),
        modifier = modifier,
        color = color,
        fontSize = fontSize.sp,
        fontWeight = fontWeight
    )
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
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
            ) {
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
                    coords.forEach { o ->
                        val y = if (o.y <= midY) o.y else midY
                        lineTo(o.x, y)
                    }
                    lineTo(w, midY)
                    close()
                }
                drawPath(path = whiteArea, color = Color(0xFFE6DAC0))

                val blackArea = Path().apply {
                    moveTo(0f, midY)
                    coords.forEach { o ->
                        val y = if (o.y >= midY) o.y else midY
                        lineTo(o.x, y)
                    }
                    lineTo(w, midY)
                    close()
                }
                drawPath(path = blackArea, color = Color(0xFF261E30))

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
                    path = linePath,
                    color = ChessLensTheme.Purple,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Small classification dots on the line (Chess.com style)
                val dotsByPly = moveDots.toMap()
                val errByPly = errorMarkers.toMap()
                coords.forEachIndexed { idx, o ->
                    val ply = points[idx].ply
                    val errColor = errByPly[ply]
                    if (errColor != null) {
                        drawCircle(color = errColor, radius = 4.5f, center = o)
                    } else {
                        val dotColor = dotsByPly[ply]
                        if (dotColor != null && ply > 0) {
                            drawCircle(color = dotColor, radius = 2.2f, center = o)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = whiteName,
                color = ChessLensTheme.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Start
            )
            Text(
                text = blackName,
                color = ChessLensTheme.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = ChessLensTheme.SurfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedNumberText(
                        target = whiteAccuracy.toFloat(),
                        format = { "%.1f".format(it) },
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 24
                    )
                    Text(
                        text = "ACPL ${Formatters.acpl(whiteAcpl)}",
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Text(
                text = "Accuracy",
                color = ChessLensTheme.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp)
            )

            Surface(
                color = ChessLensTheme.SurfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedNumberText(
                        target = blackAccuracy.toFloat(),
                        format = { "%.1f".format(it) },
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 24
                    )
                    Text(
                        text = "ACPL ${Formatters.acpl(blackAcpl)}",
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 11.sp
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
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // All 11 rows in exact Chess.com order (includes Tricky)
        MoveClassification.reportOrder.forEach { cls ->
            val wCount = whiteCounts[cls] ?: 0
            val bCount = blackCounts[cls] ?: 0
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = wCount.toString(),
                    color = if (wCount > 0) cls.color
                    else ChessLensTheme.TextSecondary.copy(alpha = 0.55f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    modifier = Modifier.weight(1.8f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(23.dp)
                            .clip(CircleShape)
                            .background(cls.color),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cls.symbol,
                            color = Color.Black,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = cls.label,
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = bCount.toString(),
                    color = if (bCount > 0) cls.color
                    else ChessLensTheme.TextSecondary.copy(alpha = 0.55f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Divider + Game Rating row (matches Chess.com bottom row)
        if (whiteGameRating != null || blackGameRating != null) {
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(ChessLensTheme.Outline.copy(alpha = 0.6f))
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = whiteGameRating?.toString() ?: "—",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Game Rating",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1.8f)
                )
                Text(
                    text = blackGameRating?.toString() ?: "—",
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
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, classification.color.copy(alpha = 0.55f))
    ) {
        Text(
            text = "${classification.symbol} ${classification.label}",
            color = classification.color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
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
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(75.dp)
            ) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(0f, h * 0.85f)
                    cubicTo(w * 0.25f, h * 0.72f, w * 0.55f, h * 0.45f, w, h * 0.12f)
                }
                drawPath(
                    path = path,
                    color = ChessLensTheme.Gold,
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = currentRating.toString(),
                        color = ChessLensTheme.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text("Today", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
                Text(
                    text = mid1.toString(),
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Text(
                    text = mid2.toString(),
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = targetRating.toString(),
                        color = ChessLensTheme.Gold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                    Text("Goal", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

private const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

@Composable
fun ChessBoard(
    fen: String = START_FEN,
    lastMoveUci: String? = null,
    flipped: Boolean = false,
    modifier: Modifier = Modifier
) {
    val boardMatrix: Array<Array<Char?>> = remember(fen) { parseFenToBoard(fen) }
    val lightSquare = Color(0xFFEBECD0)
    val darkSquare = Color(0xFF739552)
    val highlightColor = Color(0xFFF7C631).copy(alpha = 0.50f)

    val fromSq = lastMoveUci?.take(2)?.lowercase()
    val toSq = lastMoveUci?.drop(2)?.take(2)?.lowercase()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, ChessLensTheme.Outline, RoundedCornerShape(12.dp))
    ) {
        for (row in 0 until 8) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                for (col in 0 until 8) {
                    val actualRow = if (flipped) 7 - row else row
                    val actualCol = if (flipped) 7 - col else col

                    val fileChar = ('a' + actualCol)
                    val rankNum = 8 - actualRow
                    val squareName = "$fileChar$rankNum"

                    val isLight = (actualRow + actualCol) % 2 == 0
                    val baseColor = if (isLight) lightSquare else darkSquare
                    val isHighlighted = squareName == fromSq || squareName == toSq

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(if (isHighlighted) highlightColor else baseColor),
                        contentAlignment = Alignment.Center
                    ) {
                        val piece: Char? = boardMatrix[actualRow][actualCol]
                        if (piece != null) {
                            val glyph = pieceToSolidUnicode(piece)
                            val isWhite = piece in 'A'..'Z'
                            if (isWhite) {
                                Text(
                                    text = glyph,
                                    fontSize = 30.sp,
                                    color = Color(0xFF1B1B22),
                                    fontWeight = FontWeight.Black,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = glyph,
                                    fontSize = 25.sp,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                Text(
                                    text = glyph,
                                    fontSize = 28.sp,
                                    color = Color(0xFF16161C),
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    style = TextStyle(
                                        shadow = Shadow(
                                            color = Color.White.copy(alpha = 0.35f),
                                            offset = Offset(0f, 1.5f),
                                            blurRadius = 2f
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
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
            if (ch.isDigit()) {
                c += ch.digitToInt()
            } else if (c < 8) {
                rows[r][c] = ch
                c++
            }
        }
    }
    return rows
}

private fun pieceToSolidUnicode(piece: Char): String = when (piece.uppercaseChar()) {
    'K' -> "\u265A"
    'Q' -> "\u265B"
    'R' -> "\u265C"
    'B' -> "\u265D"
    'N' -> "\u265E"
    'P' -> "\u265F"
    else -> ""
}