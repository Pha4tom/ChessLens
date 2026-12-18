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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

// ─────────────────────────────────────────────────────────────
//  CUSTOM IMAGE VECTORS (clean Material-style paths)
// ─────────────────────────────────────────────────────────────

object ChessLensIcons {

    val Home: ImageVector by lazy {
        ImageVector.Builder(
            name = "Home", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(10f, 20f)
                verticalLineTo(14f)
                horizontalLineTo(14f)
                verticalLineTo(20f)
                horizontalLineTo(19f)
                verticalLineTo(12f)
                horizontalLineTo(22f)
                lineTo(12f, 3f)
                lineTo(2f, 12f)
                horizontalLineTo(5f)
                verticalLineTo(20f)
                close()
            }
        }.build()
    }

    val Games: ImageVector by lazy {
        ImageVector.Builder(
            name = "Games", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 3f)
                horizontalLineTo(11f)
                verticalLineTo(11f)
                horizontalLineTo(3f)
                close()
                moveTo(13f, 3f)
                horizontalLineTo(21f)
                verticalLineTo(11f)
                horizontalLineTo(13f)
                close()
                moveTo(3f, 13f)
                horizontalLineTo(11f)
                verticalLineTo(21f)
                horizontalLineTo(3f)
                close()
                moveTo(13f, 13f)
                horizontalLineTo(21f)
                verticalLineTo(21f)
                horizontalLineTo(13f)
                close()
            }
        }.build()
    }

    val Review: ImageVector by lazy {
        ImageVector.Builder(
            name = "Review", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 17.27f)
                lineTo(18.18f, 21f)
                lineTo(16.54f, 13.97f)
                lineTo(22f, 9.24f)
                lineTo(14.81f, 8.63f)
                lineTo(12f, 2f)
                lineTo(9.19f, 8.63f)
                lineTo(2f, 9.24f)
                lineTo(7.46f, 13.97f)
                lineTo(5.82f, 21f)
                close()
            }
        }.build()
    }

    val Insights: ImageVector by lazy {
        ImageVector.Builder(
            name = "Insights", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(16f, 6f)
                lineTo(16f, 8f)
                lineTo(18.59f, 8f)
                lineTo(13.5f, 13.09f)
                lineTo(9.5f, 9.09f)
                lineTo(3f, 15.59f)
                lineTo(4.41f, 17f)
                lineTo(9.5f, 11.91f)
                lineTo(13.5f, 15.91f)
                lineTo(20f, 9.41f)
                verticalLineTo(12f)
                horizontalLineTo(22f)
                verticalLineTo(6f)
                close()
            }
        }.build()
    }
}

// ─────────────────────────────────────────────────────────────
//  ANIMATED NUMBER
// ─────────────────────────────────────────────────────────────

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
        animationSpec = tween(durationMillis = 900),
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

// ─────────────────────────────────────────────────────────────
//  EVALUATION GRAPH (+5 to -5 area chart)
// ─────────────────────────────────────────────────────────────

@Composable
fun EvalGraph(
    points: List<EvalPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ChessLensTheme.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ChessLensTheme.Outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Evaluation",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "+5.0  ─  0.0  ─  -5.0",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(8.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
            ) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                drawLine(
                    color = ChessLensTheme.Outline,
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = ChessLensTheme.Outline.copy(alpha = 0.4f),
                    start = Offset(0f, h * 0.1f),
                    end = Offset(w, h * 0.1f),
                    strokeWidth = 1f
                )
                drawLine(
                    color = ChessLensTheme.Outline.copy(alpha = 0.4f),
                    start = Offset(0f, h * 0.9f),
                    end = Offset(w, h * 0.9f),
                    strokeWidth = 1f
                )

                if (points.isEmpty()) return@Canvas

                val maxIndex = max(1, points.size - 1)
                val mapped = points.mapIndexed { idx, pt ->
                    val x = (idx.toFloat() / maxIndex) * w
                    val clamped = EvalGraphUtils.clampForGraph(pt.evalCp) / 500f
                    val y = midY - (clamped * (h * 0.42f))
                    Offset(x, y)
                }

                val fillPath = Path().apply {
                    moveTo(0f, midY)
                    mapped.forEach { o -> lineTo(o.x, o.y) }
                    lineTo(w, midY)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            ChessLensTheme.Purple.copy(alpha = 0.45f),
                            ChessLensTheme.Purple.copy(alpha = 0.05f),
                            ChessLensTheme.Gold.copy(alpha = 0.35f)
                        )
                    )
                )

                val linePath = Path().apply {
                    moveTo(mapped.first().x, mapped.first().y)
                    mapped.drop(1).forEach { o -> lineTo(o.x, o.y) }
                }
                drawPath(
                    path = linePath,
                    color = ChessLensTheme.Purple,
                    style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                mapped.forEachIndexed { i, o ->
                    drawCircle(
                        color = if (points[i].evalCp >= 0) ChessLensTheme.Gold else ChessLensTheme.Purple,
                        radius = 3.5f,
                        center = o
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  ACCURACY CARD
// ─────────────────────────────────────────────────────────────

@Composable
fun AccuracyCard(
    whiteName: String,
    whiteAccuracy: Double,
    whiteAcpl: Double,
    blackName: String,
    blackAccuracy: Double,
    blackAcpl: Double,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ChessLensTheme.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ChessLensTheme.Outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = whiteName,
                        color = ChessLensTheme.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
                Spacer(Modifier.height(6.dp))
                AnimatedNumberText(
                    target = whiteAccuracy.toFloat(),
                    format = { "%.1f%%".format(it) },
                    color = ChessLensTheme.Gold,
                    fontSize = 26
                )
                Text(
                    text = "ACPL ${Formatters.acpl(whiteAcpl)}",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 12.sp
                )
            }

            Text(
                text = "VS",
                color = ChessLensTheme.TextSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )

            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = blackName,
                        color = ChessLensTheme.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2A2A32))
                            .border(1.dp, ChessLensTheme.TextSecondary, CircleShape)
                    )
                }
                Spacer(Modifier.height(6.dp))
                AnimatedNumberText(
                    target = blackAccuracy.toFloat(),
                    format = { "%.1f%%".format(it) },
                    color = ChessLensTheme.Purple,
                    fontSize = 26
                )
                Text(
                    text = "ACPL ${Formatters.acpl(blackAcpl)}",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  MOVE BADGE
// ─────────────────────────────────────────────────────────────

@Composable
fun MoveBadge(
    classification: MoveClassification,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = classification.color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, classification.color.copy(alpha = 0.6f))
    ) {
        Text(
            text = "${classification.symbol} ${classification.label}",
            color = classification.color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

// ─────────────────────────────────────────────────────────────
//  INTERACTIVE CHESSBOARD (solid pieces with crisp outlines)
// ─────────────────────────────────────────────────────────────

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
    val highlightColor = Color(0xFFFFD700).copy(alpha = 0.55f)

    val fromSq = lastMoveUci?.take(2)?.lowercase()
    val toSq = lastMoveUci?.drop(2)?.take(2)?.lowercase()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .border(2.dp, ChessLensTheme.Outline, RoundedCornerShape(12.dp))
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
                                // Thick dark silhouette behind + crisp white piece on top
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
                                    color = Color(0xFFFFFFFF),
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                // Solid dark piece with subtle light drop shadow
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

/** Use the solid Unicode chess set (♚♛♜♝♞♟) for both sides, then tint. */
private fun pieceToSolidUnicode(piece: Char): String = when (piece.uppercaseChar()) {
    'K' -> "\u265A" // ♚
    'Q' -> "\u265B" // ♛
    'R' -> "\u265C" // ♜
    'B' -> "\u265D" // ♝
    'N' -> "\u265E" // ♞
    'P' -> "\u265F" // ♟
    else -> ""
}