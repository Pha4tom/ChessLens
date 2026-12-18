package com.moh.chesslens

import android.util.LruCache
import androidx.compose.ui.graphics.Color
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.pgn.PgnHolder
import com.github.bhlangonijr.chesslib.game.GameResult as ChesslibGameResult
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────
//  THEME
// ─────────────────────────────────────────────────────────────

object ChessLensTheme {
    val Background = Color(0xFF0F0F13)
    val Surface = Color(0xFF1C1B22)
    val SurfaceVariant = Color(0xFF26242E)
    val Purple = Color(0xFF8A64D6)
    val PurpleDim = Color(0xFF5E4691)
    val Gold = Color(0xFFFFD700)
    val TextPrimary = Color(0xFFF2F0F7)
    val TextSecondary = Color(0xFFA9A5B8)
    val Outline = Color(0xFF3A3745)

    val WhiteWin = Color(0xFF4CAF50)
    val Draw = Color(0xFFFFC107)
    val BlackWin = Color(0xFFF44336)
}

// ─────────────────────────────────────────────────────────────
//  FORMATTING
// ─────────────────────────────────────────────────────────────

object Formatters {

    /** Format an evaluation in centipawns as "+1.25", "-0.30", or "#3". */
    fun eval(cp: Int?, mateIn: Int? = null): String {
        mateIn?.let { m ->
            return if (m > 0) "#$m" else "#-${abs(m)}"
        }
        cp ?: return "0.00"
        val pawns = cp / 100.0
        return if (pawns >= 0) "+%.2f".format(pawns) else "%.2f".format(pawns)
    }

    /** Accuracy as a percentage string, e.g. "87.6%". */
    fun accuracy(value: Double): String = "%.1f%%".format(value)

    /** Average centipawn loss, e.g. "24.3". */
    fun acpl(value: Double): String = "%.1f".format(value)

    /** Convert a White‑perspective evaluation to the side‑to‑move perspective. */
    fun toSideToMove(cp: Int, sideToMove: Side): Int =
        if (sideToMove == Side.WHITE) cp else -cp
}

// ─────────────────────────────────────────────────────────────
//  WIN PROBABILITY  (Lichess / Chess.com logistic model)
// ─────────────────────────────────────────────────────────────

object WinProbability {
    private const val K = 0.00368 // Lichess human‑games constant

    /**
     * Convert an evaluation in centipawns (White perspective) into
     * White’s expected score (0.0 – 1.0).
     */
    fun fromEval(cp: Int): Double {
        val clamped = cp.coerceIn(-1000, 1000)
        return 1.0 / (1.0 + exp(-K * clamped))
    }

    /** Expected score loss caused by a move. */
    fun loss(beforeCp: Int, afterCp: Int): Double =
        max(0.0, fromEval(beforeCp) - fromEval(afterCp))
}

// ─────────────────────────────────────────────────────────────
//  MOVE CLASSIFICATION  (thresholds from Chess.com / Lichess)
// ─────────────────────────────────────────────────────────────

object MoveClassifier {

    // Chess.com Expected‑Points cutoffs (Classification V2)
    private const val EXCELLENT_MAX = 0.02
    private const val GOOD_MAX = 0.05
    private const val INACCURACY_MAX = 0.10
    private const val MISTAKE_MAX = 0.20

    // Lichess win‑probability fallbacks (used when EP is unavailable)
    private const val LICHESS_INACCURACY = 5.0
    private const val LICHESS_MISTAKE = 10.0
    private const val LICHESS_BLUNDER = 15.0

    /**
     * Classify a move using expected‑points loss.
     *
     * Brilliant and Great are **provisional**: they require sacrifice
     * verification (done later in the engine pass).  This function only
     * assigns BEST / GOOD / INACCURACY / MISTAKE / BLUNDER.
     */
    fun classify(
        evalBeforeCp: Int?,
        evalAfterCp: Int?,
        isBestMove: Boolean,
        isBookMove: Boolean = false
    ): MoveClassification {
        if (isBookMove) return MoveClassification.BOOK
        if (isBestMove) return MoveClassification.BEST

        val cpBefore = evalBeforeCp ?: return MoveClassification.GOOD
        val cpAfter = evalAfterCp ?: return MoveClassification.GOOD

        val epLoss = WinProbability.loss(cpBefore, cpAfter)

        return when {
            epLoss <= 0.0 -> MoveClassification.BEST
            epLoss <= EXCELLENT_MAX -> MoveClassification.GOOD
            epLoss <= GOOD_MAX -> MoveClassification.GOOD
            epLoss <= INACCURACY_MAX -> MoveClassification.INACCURACY
            epLoss <= MISTAKE_MAX -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }
    }

    /**
     * Alternative Lichess‑style classification based on raw win‑probability
     * drop (percentage points).
     */
    fun classifyLichess(
        evalBeforeCp: Int,
        evalAfterCp: Int,
        isBestMove: Boolean
    ): MoveClassification {
        if (isBestMove) return MoveClassification.BEST
        val drop = (WinProbability.fromEval(evalBeforeCp) -
                WinProbability.fromEval(evalAfterCp)) * 100.0
        return when {
            drop < LICHESS_INACCURACY -> MoveClassification.GOOD
            drop < LICHESS_MISTAKE -> MoveClassification.INACCURACY
            drop < LICHESS_BLUNDER -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  ACCURACY FORMULA
// ─────────────────────────────────────────────────────────────

object AccuracyCalculator {

    /**
     * Per‑move accuracy derived from win‑probability loss.
     * A 0‑loss move = 100%, a 15‑point loss ≈ 0%.
     */
    fun perMove(evalBeforeCp: Int, evalAfterCp: Int): Double {
        val lossPoints = (WinProbability.fromEval(evalBeforeCp) -
                WinProbability.fromEval(evalAfterCp)) * 100.0
        return (100.0 - lossPoints * (100.0 / 15.0)).coerceIn(0.0, 100.0)
    }

    /**
     * Game accuracy: harmonic mean of per‑move accuracies.
     */
    fun gameAccuracy(moves: List<MoveAnalysis>): Double {
        val values = moves.map { it.accuracy }.filter { it > 0.0 }
        if (values.isEmpty()) return 100.0
        val harmonic = values.size / values.sumOf { 1.0 / it }
        return harmonic.coerceIn(0.0, 100.0)
    }

    /** Average centipawn loss (ACPL) from a list of analyses. */
    fun acpl(moves: List<MoveAnalysis>): Double {
        val losses = moves.map { it.cpLoss.toDouble() }
        return if (losses.isEmpty()) 0.0 else losses.average()
    }
}

// ─────────────────────────────────────────────────────────────
//  PGN PARSING  (chesslib)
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

    /**
     * Parse a single PGN string and return the metadata + SAN move list.
     * Throws [IllegalArgumentException] if the PGN cannot be parsed.
     *
     * Note: chesslib's [PgnHolder] only reads from a file path, so this
     * writes the PGN to a temporary file and cleans it up afterwards.
     */
    fun parse(pgn: String, tempDir: File? = null): ParsedGame {
        val dir = tempDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        val tempFile = File.createTempFile("chesslens_", ".pgn", dir)
        try {
            tempFile.writeText(pgn)

            val holder = PgnHolder(tempFile.absolutePath)
            holder.loadPgn()

            val game = holder.games.firstOrNull()
                ?: throw IllegalArgumentException("No game found in PGN")

            // chesslib requires this before getHalfMoves() has content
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

            // TimeControl lives on Event (game -> round -> event)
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

    /**
     * Extract just the SAN moves from a PGN string without full metadata.
     */
    fun extractMoves(pgn: String): List<String> = parse(pgn).movesSan

    /**
     * Convert a SAN move list into a list of UCI strings.
     * Returns null if any move is illegal.
     */
    fun sanToUci(sanMoves: List<String>): List<String>? {
        if (sanMoves.isEmpty()) return emptyList()
        return try {
            val moveList = MoveList()
            moveList.loadFromSan(sanMoves.joinToString(" "))
            moveList.map { it.toString() } // Move.toString() = lowercase UCI
        } catch (e: Exception) {
            null
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  FEN / BOARD HELPERS
// ─────────────────────────────────────────────────────────────

object FenUtils {

    /** Side to move from a FEN string. */
    fun sideToMove(fen: String): Side {
        val parts = fen.split(" ")
        return if (parts.getOrNull(1) == "b") Side.BLACK else Side.WHITE
    }

    /** Fullmove number from a FEN string (defaults to 1). */
    fun fullMoveNumber(fen: String): Int =
        fen.split(" ").getOrNull(5)?.toIntOrNull() ?: 1

    /** Returns 0 if the position is checkmate for the side to move, otherwise null. */
    fun isMateIn(fen: String): Int? {
        val board = Board()
        board.loadFromFen(fen)
        return if (board.isMated()) 0 else null
    }

    /** Simple material count (pawns=1, knights/bishops=3, rooks=5, queen=9). */
    fun materialBalance(fen: String): Int {
        val board = Board()
        board.loadFromFen(fen)
        var balance = 0
        for (square in Square.values()) {
            if (square == Square.NONE) continue
            val piece = board.getPiece(square)
            if (piece == Piece.NONE) continue
            val value = when (piece.pieceType) {
                PieceType.PAWN -> 1
                PieceType.KNIGHT -> 3
                PieceType.BISHOP -> 3
                PieceType.ROOK -> 5
                PieceType.QUEEN -> 9
                else -> 0
            }
            balance += if (piece.pieceSide == Side.WHITE) value else -value
        }
        return balance
    }
}

// ─────────────────────────────────────────────────────────────
//  EVALUATION GRAPH HELPERS
// ─────────────────────────────────────────────────────────────

object EvalGraphUtils {

    /**
     * Convert a list of side‑to‑move evaluations into White‑perspective
     * values, smoothing spikes so the graph remains readable.
     */
    fun toWhitePerspective(
        analyses: List<MoveAnalysis>,
        smoothingWindow: Int = 3
    ): List<EvalPoint> {
        val raw = analyses.map { a ->
            val cp = a.evalAfterCp ?: 0
            val side = FenUtils.sideToMove(a.fenBefore)
            val whiteCp = if (side == Side.WHITE) cp else -cp
            EvalPoint(
                ply = a.ply,
                evalCp = whiteCp,
                mateIn = a.mateInAfter,
                winProbWhite = WinProbability.fromEval(whiteCp)
            )
        }
        if (raw.size <= smoothingWindow) return raw
        return raw.mapIndexed { index, point ->
            val window = raw.subList(
                max(0, index - smoothingWindow / 2),
                min(raw.size, index + smoothingWindow / 2 + 1)
            )
            point.copy(evalCp = window.map { it.evalCp }.average().roundToInt())
        }
    }

    /** Clamp the eval for the graph Y‑axis to ±5 pawns (±500 cp). */
    fun clampForGraph(cp: Int): Int = cp.coerceIn(-500, 500)
}

// ─────────────────────────────────────────────────────────────
//  LRU CACHE FOR FEN EVALUATIONS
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

// ─────────────────────────────────────────────────────────────
//  SMALL EXTENSIONS
// ─────────────────────────────────────────────────────────────

fun Int.toPawns(): Double = this / 100.0

fun Double.toCp(): Int = (this * 100).roundToInt()

/** Convert a PGN result string into a human‑readable label. */
fun GameResult.readable(): String = when (this) {
    GameResult.WHITE_WIN -> "White wins"
    GameResult.BLACK_WIN -> "Black wins"
    GameResult.DRAW -> "Draw"
    GameResult.UNKNOWN -> "Unknown"
}