package com.moh.chesslens

import android.util.LruCache
import androidx.compose.ui.graphics.Color
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.game.GameResult as ChesslibGameResult
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.pgn.PgnHolder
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

    fun toSideToMove(cp: Int, sideToMove: Side): Int =
        if (sideToMove == Side.WHITE) cp else -cp
}

// ─────────────────────────────────────────────────────────────
//  WIN PROBABILITY / EXPECTED POINTS
// ─────────────────────────────────────────────────────────────

object WinProbability {
    private const val K = 0.00368208

    fun fromEval(cp: Int): Double {
        val clamped = cp.coerceIn(-10_000, 10_000)
        return 1.0 / (1.0 + exp(-K * clamped))
    }

    fun fromEval(cp: Int?, mateIn: Int?): Double {
        if (mateIn != null) {
            return if (mateIn > 0) 1.0 else 0.0
        }
        return fromEval(cp ?: 0)
    }

    fun winPercent(cp: Int): Double =
        50.0 + 50.0 * (2.0 / (1.0 + exp(-K * cp)) - 1.0)

    fun loss(beforeCp: Int, afterCp: Int): Double =
        max(0.0, fromEval(beforeCp) - fromEval(afterCp))

    fun loss(
        beforeCp: Int?,
        beforeMate: Int?,
        afterCp: Int?,
        afterMate: Int?
    ): Double {
        val b = fromEval(beforeCp, beforeMate)
        val a = fromEval(afterCp, afterMate)
        return max(0.0, b - a)
    }
}

// ─────────────────────────────────────────────────────────────
//  OPENING BOOK
// ─────────────────────────────────────────────────────────────

object OpeningBook {

    private val prefixes: Set<String> = setOf(
        "e4 e5 Nf3 Nc6 Bb5",
        "e4 e5 Nf3 Nc6 Bc4",
        "e4 e5 Nf3 Nc6 d4",
        "e4 e5 Nf3 Nf6",
        "e4 e5 Nf3 d6",
        "e4 e5 Nc3",
        "e4 e5 f4",
        "e4 e5 Bc4",
        "e4 e5 d4",
        "e4 c5 Nf3 d6",
        "e4 c5 Nf3 Nc6",
        "e4 c5 Nf3 e6",
        "e4 c5 Nc3",
        "e4 c5 c3",
        "e4 c5 d4",
        "e4 e6 d4 d5",
        "e4 e6 d4 d5 Nc3",
        "e4 e6 d4 d5 Nf3",
        "e4 e6 d4 d5 e5",
        "e4 e6 d4 d5 exd5",
        "e4 c6 d4 d5",
        "e4 c6 d4 d5 Nc3",
        "e4 c6 d4 d5 Nf3",
        "e4 c6 d4 d5 e5",
        "e4 d5 exd5",
        "e4 d5 exd5 Qxd5 Nc3",
        "e4 d6 d4 Nf6",
        "e4 g6 d4 Bg7",
        "e4 Nf6 e5 Nd5",
        "d4 d5 c4",
        "d4 d5 c4 e6",
        "d4 d5 c4 c6",
        "d4 d5 c4 dxc4",
        "d4 d5 Nf3",
        "d4 Nf6 c4 g6",
        "d4 Nf6 c4 e6",
        "d4 Nf6 c4 c5",
        "d4 Nf6 c4 d5",
        "d4 f5",
        "d4 e6",
        "d4 c5",
        "c4 e5",
        "c4 c5",
        "c4 Nf6 Nc3",
        "c4 g6",
        "Nf3 d5 g3",
        "Nf3 Nf6 c4",
        "Nf3 d5",
        "b3",
        "f4"
    )

    private val firstMoveWhitelist = setOf(
        "e4", "d4", "Nf3", "c4", "g3", "b3", "f4",
        "Nc3", "e3", "d3", "c3", "b4", "g4"
    )

    fun isBookMove(sanMovesUpToPly: List<String>): Boolean {
        if (sanMovesUpToPly.isEmpty()) return false
        val first = sanMovesUpToPly.first()
        if (first !in firstMoveWhitelist) return false

        if (sanMovesUpToPly.size <= 10) {
            val joined = sanMovesUpToPly.joinToString(" ")
            if (prefixes.any { prefix ->
                    prefix == joined ||
                            prefix.startsWith("$joined ") ||
                            joined.startsWith("$prefix ")
                }
            ) {
                return true
            }
        }
        return sanMovesUpToPly.size <= 3
    }
}

// ─────────────────────────────────────────────────────────────
//  MOVE CLASSIFICATION
// ─────────────────────────────────────────────────────────────

object MoveClassifier {

    private const val BEST_MAX = 0.005
    private const val EXCELLENT_MAX = 0.02
    private const val GOOD_MAX = 0.05
    private const val INACCURACY_MAX = 0.10
    private const val MISTAKE_MAX = 0.20

    private fun generosityForRating(rating: Int?): Double {
        return when {
            rating == null -> 1.0
            rating < 1000 -> 1.35
            rating < 1300 -> 1.22
            rating < 1600 -> 1.12
            rating < 2000 -> 1.04
            else -> 1.0
        }
    }

    fun classify(
        evalBeforeCp: Int?,
        evalAfterCp: Int?,
        isBestMove: Boolean,
        isBookMove: Boolean = false,
        isMissCandidate: Boolean = false,
        rating: Int? = null
    ): MoveClassification {
        if (isBookMove) return MoveClassification.BOOK
        if (isBestMove) {
            val epLoss = WinProbability.loss(evalBeforeCp ?: 0, evalAfterCp ?: 0)
            return if (epLoss <= BEST_MAX * generosityForRating(rating)) {
                MoveClassification.BEST
            } else {
                MoveClassification.EXCELLENT
            }
        }
        if (isMissCandidate) return MoveClassification.MISS

        val cpBefore = evalBeforeCp ?: return MoveClassification.GOOD
        val cpAfter = evalAfterCp ?: return MoveClassification.GOOD

        val epLoss = WinProbability.loss(cpBefore, cpAfter)
        val g = generosityForRating(rating)

        return when {
            epLoss <= 0.0 -> MoveClassification.BEST
            epLoss <= EXCELLENT_MAX * g -> MoveClassification.EXCELLENT
            epLoss <= GOOD_MAX * g -> MoveClassification.GOOD
            epLoss <= INACCURACY_MAX * g -> MoveClassification.INACCURACY
            epLoss <= MISTAKE_MAX * g -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }
    }

    fun classifyLichess(
        evalBeforeCp: Int,
        evalAfterCp: Int,
        isBestMove: Boolean
    ): MoveClassification = classify(evalBeforeCp, evalAfterCp, isBestMove)
}

// ─────────────────────────────────────────────────────────────
//  ACCURACY FORMULA
// ─────────────────────────────────────────────────────────────

object AccuracyCalculator {

    private const val ACC_EXP_MULT = 103.1668100711649
    private const val ACC_EXP_SLOPE = 0.043544153754487161
    private const val ACC_OFFSET = 3.16688100711649

    fun perMove(evalBeforeCp: Int, evalAfterCp: Int): Double {
        val wpBefore = WinProbability.fromEval(evalBeforeCp)
        val wpAfter = WinProbability.fromEval(evalAfterCp)
        val dropPct = max(0.0, (wpBefore - wpAfter) * 100.0)
        val acc = ACC_EXP_MULT * exp(-ACC_EXP_SLOPE * dropPct) - ACC_OFFSET
        return acc.coerceIn(0.0, 100.0)
    }

    fun perMove(
        evalBeforeCp: Int?,
        mateBefore: Int?,
        evalAfterCp: Int?,
        mateAfter: Int?
    ): Double {
        val wpBefore = WinProbability.fromEval(evalBeforeCp, mateBefore)
        val wpAfter = WinProbability.fromEval(evalAfterCp, mateAfter)
        val dropPct = max(0.0, (wpBefore - wpAfter) * 100.0)
        val acc = ACC_EXP_MULT * exp(-ACC_EXP_SLOPE * dropPct) - ACC_OFFSET
        return acc.coerceIn(0.0, 100.0)
    }

    fun gameAccuracy(moves: List<MoveAnalysis>): Double {
        val values = moves.map { it.accuracy }.filter { it > 0.0 }
        if (values.isEmpty()) return 100.0
        val harmonic = values.size / values.sumOf { 1.0 / it }
        return harmonic.coerceIn(0.0, 100.0)
    }

    fun acpl(moves: List<MoveAnalysis>): Double {
        val losses = moves.map { it.cpLoss.toDouble() }
        return if (losses.isEmpty()) 0.0 else losses.average()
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

    fun parse(pgn: String, tempDir: File? = null): ParsedGame {
        val dir = tempDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        val tempFile = File.createTempFile("chesslens_", ".pgn", dir)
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

    /**
     * Self-contained 8x8 attack check (chesslib's Board does not expose a
     * public isSquareAttacked(Square, Side) method in 1.3.7).
     */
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
        val stepFile = Integer.signum(df)
        val stepRank = Integer.signum(dr)
        var f = fromFile + stepFile
        var r = fromRank + stepRank
        val endFile = fromFile + df
        val endRank = fromRank + dr
        while (f != endFile || r != endRank) {
            val sq = Square.encode(
                com.github.bhlangonijr.chesslib.Rank.allRanks[r],
                com.github.bhlangonijr.chesslib.File.allFiles[f]
            )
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