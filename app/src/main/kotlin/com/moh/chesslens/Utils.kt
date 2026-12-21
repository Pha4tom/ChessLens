package com.moh.chesslens

import android.util.LruCache
import androidx.compose.ui.graphics.Color
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.File
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Rank
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.game.GameResult as ChesslibGameResult
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.pgn.PgnHolder
import java.io.File as JavaFile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ─────────────────────────────────────────────────────────────
//  THEME
// ─────────────────────────────────────────────────────────────

object ChessLensTheme {
    val Background = Color(0xFF0F1116)
    val Surface = Color(0xFF181B22)
    val SurfaceVariant = Color(0xFF232733)
    val Purple = Color(0xFF8A64D6)
    val PurpleDim = Color(0xFF5E4691)
    val Gold = Color(0xFFF7C631)
    val GoldBright = Color(0xFFFFD700)
    val TextPrimary = Color(0xFFF4F6FA)
    val TextSecondary = Color(0xFF8F96A6)
    val Outline = Color(0xFF2B303D)

    val WhiteWin = Color(0xFF81B64C)
    val Draw = Color(0xFF8F96A6)
    val BlackWin = Color(0xFFFA412D)
}

// ─────────────────────────────────────────────────────────────
//  FORMATTING
// ─────────────────────────────────────────────────────────────

object Formatters {

    fun eval(cp: Int?, mateIn: Int? = null): String {
        mateIn?.let { m ->
            return if (m > 0) "#$m" else "#-${abs(m)}"
        }
        cp ?: return "0.00"
        val pawns = cp / 100.0
        return if (pawns >= 0) "+%.2f".format(pawns) else "%.2f".format(pawns)
    }

    fun accuracy(value: Double): String = "%.1f".format(value)
    fun acpl(value: Double): String = "%.1f".format(value)
}

// ─────────────────────────────────────────────────────────────
//  RATING-AWARE WIN PROBABILITY / EXPECTED POINTS
// ─────────────────────────────────────────────────────────────

object WinProbability {
    private const val DEFAULT_K = 0.00368208

    /** Rating-aware logistic slope: lower Elo converts small edges less reliably. */
    fun kForRating(rating: Int?): Double = when {
        rating == null -> DEFAULT_K
        rating < 1000 -> 0.00320
        rating < 1400 -> 0.00345
        rating < 1800 -> DEFAULT_K
        rating < 2200 -> 0.00390
        else -> 0.00410
    }

    fun fromEval(cp: Int, rating: Int? = null): Double {
        val clamped = cp.coerceIn(-10_000, 10_000)
        return 1.0 / (1.0 + exp(-kForRating(rating) * clamped))
    }

    fun fromEval(cp: Int?, mateIn: Int?, rating: Int? = null): Double {
        if (mateIn != null) return if (mateIn > 0) 1.0 else 0.0
        return fromEval(cp ?: 0, rating)
    }

    fun loss(beforeCp: Int, afterCp: Int, rating: Int? = null): Double =
        max(0.0, fromEval(beforeCp, rating) - fromEval(afterCp, rating))

    fun loss(
        beforeCp: Int?,
        beforeMate: Int?,
        afterCp: Int?,
        afterMate: Int?,
        rating: Int? = null
    ): Double {
        val b = fromEval(beforeCp, beforeMate, rating)
        val a = fromEval(afterCp, afterMate, rating)
        return max(0.0, b - a)
    }
}

// ─────────────────────────────────────────────────────────────
//  OPENING BOOK (contiguous prefix only)
// ─────────────────────────────────────────────────────────────

object OpeningBook {

    private val lines: Set<String> = setOf(
        "e4 e5 Nf3 Nc6 Bb5", "e4 e5 Nf3 Nc6 Bc4", "e4 e5 Nf3 Nc6 d4",
        "e4 e5 Nf3 Nf6", "e4 e5 Nf3 d6", "e4 e5 Nc3", "e4 e5 f4",
        "e4 e5 Bc4", "e4 e5 d4",
        "e4 c5 Nf3 d6", "e4 c5 Nf3 Nc6", "e4 c5 Nf3 e6", "e4 c5 Nc3",
        "e4 c5 c3", "e4 c5 d4",
        "e4 e6 d4 d5", "e4 e6 d4 d5 Nc3", "e4 e6 d4 d5 Nf3",
        "e4 e6 d4 d5 e5", "e4 e6 d4 d5 exd5",
        "e4 c6 d4 d5", "e4 c6 d4 d5 Nc3", "e4 c6 d4 d5 Nf3",
        "e4 c6 d4 d5 e5",
        "e4 d5 exd5", "e4 d5 exd5 Qxd5 Nc3",
        "e4 d6 d4 Nf6", "e4 g6 d4 Bg7", "e4 Nf6 e5 Nd5",
        "d4 d5 c4", "d4 d5 c4 e6", "d4 d5 c4 c6", "d4 d5 c4 dxc4",
        "d4 d5 Nf3", "d4 Nf6 c4 g6", "d4 Nf6 c4 e6", "d4 Nf6 c4 c5",
        "d4 Nf6 c4 d5", "d4 f5", "d4 e6", "d4 c5",
        "c4 e5", "c4 c5", "c4 Nf6 Nc3", "c4 g6",
        "Nf3 d5 g3", "Nf3 Nf6 c4", "Nf3 d5",
        "b3", "f4"
    )

    private val firstMoves = setOf(
        "e4", "d4", "Nf3", "c4", "g3", "b3", "f4",
        "Nc3", "e3", "d3", "c3", "b4", "g4"
    )

    /**
     * True only if the entire sequence from ply 1 is still inside an opening prefix.
     * Caller must track an `inBook` flag and stop calling once false.
     */
    fun isBookMove(sanMovesUpToPly: List<String>): Boolean {
        if (sanMovesUpToPly.isEmpty()) return false
        if (sanMovesUpToPly.first() !in firstMoves) return false
        if (sanMovesUpToPly.size > 10) return false

        val joined = sanMovesUpToPly.joinToString(" ")
        return lines.any { line ->
            line == joined || line.startsWith("$joined ")
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  ACCURACY (Fixed Lichess/CAPS curve + volatility-weighted blend)
// ─────────────────────────────────────────────────────────────

object AccuracyCalculator {

    private const val ACC_EXP_MULT = 103.1668100711649
    private const val ACC_EXP_SLOPE = 0.043544153754487161

    // Exact offset so drop = 0.0 gives 100.0 cleanly (fixes 166881 vs 166810 typo)
    private const val ACC_OFFSET = ACC_EXP_MULT - 100.0

    private const val MIN_ACC_FLOOR = 1e-6

    fun perMove(evalBeforeCp: Int, evalAfterCp: Int, rating: Int? = null): Double {
        val wpBefore = WinProbability.fromEval(evalBeforeCp, rating)
        val wpAfter = WinProbability.fromEval(evalAfterCp, rating)
        val dropPct = max(0.0, (wpBefore - wpAfter) * 100.0)
        val acc = ACC_EXP_MULT * exp(-ACC_EXP_SLOPE * dropPct) - ACC_OFFSET
        return acc.coerceIn(0.0, 100.0)
    }

    fun perMove(
        evalBeforeCp: Int?,
        mateBefore: Int?,
        evalAfterCp: Int?,
        mateAfter: Int?,
        rating: Int? = null
    ): Double {
        val wpBefore = WinProbability.fromEval(evalBeforeCp, mateBefore, rating)
        val wpAfter = WinProbability.fromEval(evalAfterCp, mateAfter, rating)
        val dropPct = max(0.0, (wpBefore - wpAfter) * 100.0)
        val acc = ACC_EXP_MULT * exp(-ACC_EXP_SLOPE * dropPct) - ACC_OFFSET
        return acc.coerceIn(0.0, 100.0)
    }

    /**
     * Lichess-style accuracy:
     * - Book moves and forced moves (1 legal move) count as 100% and don't drag the score.
     * - Weighted mean uses inverse local win% volatility (calm positions weigh more).
     * - Blended 50/50 with harmonic mean so blunders still penalize without one move
     *   destroying the whole score.
     * - Zero accuracies are clamped to 1e-6, not dropped.
     */
    fun gameAccuracy(
        moves: List<MoveAnalysis>,
        rating: Int? = null
    ): Double {
        if (moves.isEmpty()) return 100.0

        val scored = moves.mapIndexed { idx, m ->
            val isTrivial = m.isBookMove || m.isForcedMove ||
                    m.classification == MoveClassification.BOOK
            val acc = if (isTrivial) 100.0 else m.accuracy.coerceIn(MIN_ACC_FLOOR, 100.0)
            val wp = WinProbability.fromEval(m.evalBeforeCp, m.mateInBefore, rating) * 100.0
            ScoredMove(idx, m, acc, wp, isTrivial)
        }

        // Harmonic mean over non-trivial moves (clamped floor prevents dropping 0)
        val nonTrivial = scored.filter { !it.isTrivial }
        val harmonic: Double = if (nonTrivial.isEmpty()) {
            100.0
        } else {
            val sumInv = nonTrivial.sumOf { 1.0 / max(MIN_ACC_FLOOR, it.acc) }
            (nonTrivial.size / sumInv).coerceIn(0.0, 100.0)
        }

        // Volatility-weighted arithmetic mean over all moves
        var weightSum = 0.0
        var weightedSum = 0.0
        for (s in scored) {
            val start = max(0, s.index - 2)
            val end = min(scored.size - 1, s.index + 2)
            val window = scored.subList(start, end + 1).map { it.wp }
            val mean = window.average()
            val variance = window.sumOf { (it - mean) * (it - mean) } / window.size
            val stdDev = sqrt(variance).coerceIn(0.0, 100.0)

            // Quiet/stable positions weigh more; chaotic tactical positions weigh less
            val volatilityWeight = max(0.5, 1.0 - (stdDev / 100.0))
            val w = if (s.isTrivial) volatilityWeight * 0.25 else volatilityWeight

            weightSum += w
            weightedSum += w * s.acc
        }

        val weightedMean = if (weightSum > 0.0) weightedSum / weightSum else harmonic

        // If every move was book/forced, return 100
        if (nonTrivial.isEmpty()) return weightedMean.coerceIn(0.0, 100.0)

        val blended = 0.5 * weightedMean + 0.5 * harmonic
        return blended.coerceIn(0.0, 100.0)
    }

    fun acpl(moves: List<MoveAnalysis>): Double {
        val losses = moves.map { it.cpLoss.toDouble() }
        return if (losses.isEmpty()) 0.0 else losses.average()
    }

    private data class ScoredMove(
        val index: Int,
        val move: MoveAnalysis,
        val acc: Double,
        val wp: Double,
        val isTrivial: Boolean
    )
}

// ─────────────────────────────────────────────────────────────
//  GAME RATING ESTIMATOR
// ─────────────────────────────────────────────────────────────

object RatingEstimator {

    fun estimate(
        accuracy: Double,
        counts: Map<MoveClassification, Int>,
        won: Boolean,
        lost: Boolean,
        opponentRating: Int? = null
    ): Int {
        val blunders = counts[MoveClassification.BLUNDER] ?: 0
        val mistakes = counts[MoveClassification.MISTAKE] ?: 0
        val misses = counts[MoveClassification.MISS] ?: 0
        val inaccuracies = counts[MoveClassification.INACCURACY] ?: 0

        val base = 380.0 + (accuracy - 50.0) * 26.0
        val penalty = blunders * 170.0 + mistakes * 80.0 +
                misses * 110.0 + inaccuracies * 20.0
        val resultBonus = when {
            won -> 350.0
            lost -> -80.0
            else -> 0.0
        }

        // If opponent Elo is known and game was decisive, anchor slightly toward it
        val opponentAdjust = if (opponentRating != null && (won || lost)) {
            val expected = base - penalty + resultBonus
            (expected * 0.75 + opponentRating * 0.25)
        } else {
            base - penalty + resultBonus
        }

        return opponentAdjust.roundToInt().coerceIn(400, 2800)
    }
}

// ─────────────────────────────────────────────────────────────
//  PGN PARSING
// ─────────────────────────────────────────────────────────────

object PgnParser {

    data class ParsedGame(
        val white: String,
        val black: String,
        val whiteRating: Int?,
        val blackRating: Int?,
        val result: GameResult,
        val timeControl: String,
        val date: String,
        val movesSan: List<String>
    )

    fun parse(pgn: String, tempDir: JavaFile? = null): ParsedGame {
        val dir = tempDir ?: JavaFile(System.getProperty("java.io.tmpdir") ?: ".")
        val tempFile = JavaFile.createTempFile("chesslens_", ".pgn", dir)
        try {
            tempFile.writeText(pgn)

            val holder = PgnHolder(tempFile.absolutePath)
            holder.loadPgn()

            val game = holder.games.firstOrNull()
                ?: throw IllegalArgumentException("No game found in PGN")

            game.loadMoveText()
            val sanMoves = game.halfMoves.toSanArray().toList()

            val chessLensResult = when (game.result) {
                ChesslibGameResult.WHITE_WON -> GameResult.WHITE_WIN
                ChesslibGameResult.BLACK_WON -> GameResult.BLACK_WIN
                ChesslibGameResult.DRAW -> GameResult.DRAW
                else -> GameResult.UNKNOWN
            }

            val whitePlayer = game.whitePlayer
            val blackPlayer = game.blackPlayer

            val timeControl = try {
                game.round?.event?.timeControl?.toPGNString() ?: ""
            } catch (e: Exception) {
                ""
            }

            return ParsedGame(
                white = whitePlayer?.name ?: "Unknown",
                black = blackPlayer?.name ?: "Unknown",
                whiteRating = whitePlayer?.elo?.takeIf { it > 0 },
                blackRating = blackPlayer?.elo?.takeIf { it > 0 },
                result = chessLensResult,
                timeControl = timeControl,
                date = game.date ?: "",
                movesSan = sanMoves
            )
        } finally {
            tempFile.delete()
        }
    }

    fun extractMoves(pgn: String): List<String> = parse(pgn).movesSan

    fun sanToUci(sanMoves: List<String>): List<String>? {
        if (sanMoves.isEmpty()) return emptyList()
        return try {
            val moveList = MoveList()
            moveList.loadFromSan(sanMoves.joinToString(" "))
            moveList.map { it.toString() }
        } catch (e: Exception) {
            null
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  FEN / BOARD HELPERS
// ─────────────────────────────────────────────────────────────

object FenUtils {

    fun sideToMove(fen: String): Side {
        val parts = fen.split(" ")
        return if (parts.getOrNull(1) == "b") Side.BLACK else Side.WHITE
    }

    fun fullMoveNumber(fen: String): Int =
        fen.split(" ").getOrNull(5)?.toIntOrNull() ?: 1

    fun isMateIn(fen: String): Int? {
        val board = Board()
        board.loadFromFen(fen)
        return if (board.isMated()) 0 else null
    }

    fun materialBalance(fen: String): Int {
        val board = Board()
        board.loadFromFen(fen)
        return materialBalance(board)
    }

    fun materialBalance(board: Board): Int {
        var balance = 0
        for (square in Square.values()) {
            if (square == Square.NONE) continue
            val piece = board.getPiece(square)
            if (piece == Piece.NONE) continue
            val value = pieceValue(piece.pieceType)
            balance += if (piece.pieceSide == Side.WHITE) value else -value
        }
        return balance
    }

    fun pieceValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> 1
        PieceType.KNIGHT -> 3
        PieceType.BISHOP -> 3
        PieceType.ROOK -> 5
        PieceType.QUEEN -> 9
        else -> 0
    }

    fun pieceValue(piece: Piece): Int =
        if (piece == Piece.NONE) 0 else pieceValue(piece.pieceType)

    fun isSquareAttackedBy(board: Board, square: Square, bySide: Side): Boolean {
        if (square == Square.NONE) return false

        val targetFile = square.file.ordinal
        val targetRank = square.rank.ordinal

        for (sq in Square.values()) {
            if (sq == Square.NONE) continue
            val piece = board.getPiece(sq)
            if (piece == Piece.NONE || piece.pieceSide != bySide) continue

            val f = sq.file.ordinal
            val r = sq.rank.ordinal
            val df = targetFile - f
            val dr = targetRank - r
            val adf = abs(df)
            val adr = abs(dr)

            when (piece.pieceType) {
                PieceType.PAWN -> {
                    val dir = if (bySide == Side.WHITE) 1 else -1
                    if (adf == 1 && dr == dir) return true
                }
                PieceType.KNIGHT -> {
                    if ((adf == 1 && adr == 2) || (adf == 2 && adr == 1)) return true
                }
                PieceType.KING -> {
                    if (adf <= 1 && adr <= 1 && (adf + adr) > 0) return true
                }
                PieceType.BISHOP -> {
                    if (adf == adr && adf > 0 && isPathClear(board, f, r, df, dr)) return true
                }
                PieceType.ROOK -> {
                    if ((df == 0 || dr == 0) && adf + adr > 0 &&
                        isPathClear(board, f, r, df, dr)
                    ) return true
                }
                PieceType.QUEEN -> {
                    val diagonal = adf == adr && adf > 0
                    val straight = (df == 0 || dr == 0) && adf + adr > 0
                    if ((diagonal || straight) && isPathClear(board, f, r, df, dr)) {
                        return true
                    }
                }
                else -> Unit
            }
        }
        return false
    }

    private fun isPathClear(board: Board, fromFile: Int, fromRank: Int, df: Int, dr: Int): Boolean {
        val stepFile = when {
            df > 0 -> 1
            df < 0 -> -1
            else -> 0
        }
        val stepRank = when {
            dr > 0 -> 1
            dr < 0 -> -1
            else -> 0
        }
        var f = fromFile + stepFile
        var r = fromRank + stepRank
        val endFile = fromFile + df
        val endRank = fromRank + dr
        while (f != endFile || r != endRank) {
            if (f !in 0..7 || r !in 0..7) return false
            val sq = Square.encode(Rank.allRanks[r], File.allFiles[f])
            if (board.getPiece(sq) != Piece.NONE) return false
            f += stepFile
            r += stepRank
        }
        return true
    }
}

// ─────────────────────────────────────────────────────────────
//  EVALUATION GRAPH HELPERS
// ─────────────────────────────────────────────────────────────

object EvalGraphUtils {

    fun toWhitePerspective(
        analyses: List<MoveAnalysis>,
        smoothingWindow: Int = 1
    ): List<EvalPoint> {
        if (analyses.isEmpty()) return emptyList()
        val raw = mutableListOf<EvalPoint>()
        raw.add(
            EvalPoint(
                ply = 0,
                evalCp = 20,
                mateIn = null,
                winProbWhite = WinProbability.fromEval(20)
            )
        )
        analyses.forEach { a ->
            val cpMover = a.evalAfterCp ?: 0
            val side = FenUtils.sideToMove(a.fenBefore)
            val whiteCp = if (side == Side.WHITE) cpMover else -cpMover
            val whiteMate = if (side == Side.WHITE) a.mateInAfter else a.mateInAfter?.let { -it }
            raw.add(
                EvalPoint(
                    ply = a.ply,
                    evalCp = whiteCp,
                    mateIn = whiteMate,
                    winProbWhite = WinProbability.fromEval(whiteCp, whiteMate)
                )
            )
        }
        if (smoothingWindow <= 1 || raw.size <= 2) return raw
        return raw.mapIndexed { index, point ->
            val window = raw.subList(
                max(0, index - smoothingWindow / 2),
                min(raw.size, index + smoothingWindow / 2 + 1)
            )
            point.copy(evalCp = window.map { it.evalCp }.average().roundToInt())
        }
    }

    fun clampForGraph(cp: Int): Int = cp.coerceIn(-500, 500)
}

// ─────────────────────────────────────────────────────────────
//  LRU CACHE
// ─────────────────────────────────────────────────────────────

class FenEvalCache(maxSize: Int = 512) {

    data class Entry(
        val bestMoveUci: String,
        val evalCp: Int,
        val mateIn: Int? = null
    )

    private val cache = LruCache<String, Entry>(maxSize)

    fun key(fen: String, depth: Int, multiPv: Int): String =
        "$fen|d$depth|p$multiPv"

    fun get(fen: String, depth: Int, multiPv: Int): Entry? =
        cache.get(key(fen, depth, multiPv))

    fun put(fen: String, depth: Int, multiPv: Int, entry: Entry) {
        cache.put(key(fen, depth, multiPv), entry)
    }

    fun clear() = cache.evictAll()
}

fun Int.toPawns(): Double = this / 100.0
fun Double.toCp(): Int = (this * 100).roundToInt()

fun GameResult.readable(): String = when (this) {
    GameResult.WHITE_WIN -> "White wins"
    GameResult.BLACK_WIN -> "Black wins"
    GameResult.DRAW -> "Draw"
    GameResult.UNKNOWN -> "Unknown"
}