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
import kotlin.math.pow
import kotlin.math.roundToInt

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

object Formatters {
    fun eval(cp: Int?, mateIn: Int? = null): String {
        mateIn?.let { m -> return if (m > 0) "#$m" else "#-${abs(m)}" }
        cp ?: return "0.00"
        val pawns = cp / 100.0
        return if (pawns >= 0) "+%.2f".format(pawns) else "%.2f".format(pawns)
    }
    fun accuracy(value: Double): String = "%.1f".format(value)
    fun acpl(value: Double): String = "%.1f".format(value)
}

object WinProbability {
    const val K_CLASS = 0.00368208
    const val K_ACC = 0.0030
    private const val K_MIN = 0.0030
    private const val K_MAX = 0.0042
    private const val ELO_MIN = 400.0
    private const val ELO_MAX = 2600.0

    fun kForRating(rating: Int?): Double {
        if (rating == null || rating <= 0) return K_CLASS
        val t = ((rating - ELO_MIN) / (ELO_MAX - ELO_MIN)).coerceIn(0.0, 1.0)
        return K_MIN + t * (K_MAX - K_MIN)
    }

    fun fromEvalClass(cp: Int): Double {
        val c = cp.coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-K_CLASS * c))
    }

    fun fromEvalClass(cp: Int?, mateIn: Int?, rating: Int? = null): Double {
        if (mateIn != null) return if (mateIn > 0) 1.0 else 0.0
        val c = (cp ?: 0).coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-kForRating(rating) * c))
    }

    fun fromEvalAcc(cp: Int): Double {
        val c = cp.coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-K_ACC * c))
    }

    fun fromEvalAcc(cp: Int?, mateIn: Int?): Double {
        if (mateIn != null) return if (mateIn > 0) 1.0 else 0.0
        return fromEvalAcc(cp ?: 0)
    }

    fun fromEval(cp: Int): Double = fromEvalClass(cp)
    fun fromEval(cp: Int?, mateIn: Int?): Double = fromEvalClass(cp, mateIn)
    fun fromEval(cp: Int?, mateIn: Int?, rating: Int?): Double = fromEvalClass(cp, mateIn, rating)

    fun loss(beforeCp: Int, afterCp: Int): Double =
        max(0.0, fromEvalClass(beforeCp) - fromEvalClass(afterCp))

    fun loss(beforeCp: Int?, beforeMate: Int?, afterCp: Int?, afterMate: Int?, rating: Int? = null): Double {
        val b = fromEvalClass(beforeCp, beforeMate)
        val a = fromEvalClass(afterCp, afterMate)
        return max(0.0, b - a)
    }
}

object OpeningBook {
    private val epdSet: Set<String> by lazy { buildBookEpds() }

    fun epd(fen: String): String = fen.split(" ").take(4).joinToString(" ")

    fun isBookPosition(fenAfter: String): Boolean = epdSet.contains(epd(fenAfter))

    fun isBookMove(sanMovesUpToPly: List<String>): Boolean {
        if (sanMovesUpToPly.isEmpty()) return false
        return try {
            val ml = MoveList()
            ml.loadFromSan(sanMovesUpToPly.joinToString(" "))
            val board = Board()
            ml.forEach { board.doMove(it) }
            isBookPosition(board.fen)
        } catch (_: Exception) { false }
    }

    private fun buildBookEpds(): Set<String> {
        val lines = listOf(
            "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7",
            "e4 e5 Nf3 Nc6 Bb5 a6 Bxc6 dxc6",
            "e4 e5 Nf3 Nc6 Bc4 Bc5 c3 Nf6 d4",
            "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5 d5 exd5",
            "e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Nf6",
            "e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Bc5",
            "e4 e5 Nf3 Nf6 Nxe5 d6 Nf3 Nxe4",
            "e4 e5 Nf3 Nf6 Nc3 Nc6 Bb5",
            "e4 e5 Nf3 d6 d4 exd4 Nxd4 Nf6",
            "e4 e5 Nf3 d6 Bc4 Be7 d4",
            "e4 e5 Nc3 Nf6 f4 d5 fxe5",
            "e4 e5 Nc3 Nf6 g3 d5 exd5",
            "e4 e5 f4 exf4 Nf3 g5 h4",
            "e4 e5 f4 exf4 Nf3 d5 exd5",
            "e4 e5 Bc4 Nf6 d3 c6 Nf3",
            "e4 e5 d4 exd4 Qxd4 Nc6 Qe3",
            "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6",
            "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6",
            "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 Nf6 Nc3 e5",
            "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 g6",
            "e4 c5 Nf3 Nc6 Bb5 g6 Bxc6 dxc6",
            "e4 c5 Nf3 Nc6 Bb5 d6 O-O Bd7",
            "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nc6",
            "e4 c5 Nf3 e6 d4 cxd4 Nxd4 a6",
            "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nf6",
            "e4 c5 Nc3 Nc6 g3 g6 Bg2 Bg7",
            "e4 c5 Nc3 Nc6 Nf3 e6 d4",
            "e4 c5 c3 d5 exd5 Qxd5 d4 Nf6",
            "e4 c5 c3 Nf6 e5 Nd5 d4 cxd4",
            "e4 c5 d4 cxd4 Nf3 e5 c3",
            "e4 e6 d4 d5 Nc3 Bb4 e5 c5",
            "e4 e6 d4 d5 Nc3 Nf6 e5 Nfd7",
            "e4 e6 d4 d5 Nc3 dxe4 Nxe4 Nd7",
            "e4 e6 d4 d5 Nf3 Nf6 e5 Nfd7",
            "e4 e6 d4 d5 Nf3 c5 c3 Nc6",
            "e4 e6 d4 d5 e5 c5 c3 Nc6 Nf3",
            "e4 e6 d4 d5 exd5 exd5 Nf3 Nf6",
            "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Bf5",
            "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Nd7",
            "e4 c6 d4 d5 Nf3 Nf6 e5 Ne4",
            "e4 c6 d4 d5 e5 Bf5 Nf3 e6",
            "e4 c6 d4 d5 exd5 cxd5 c4 Nf6",
            "e4 d5 exd5 Qxd5 Nc3 Qa5 d4 Nf6",
            "e4 d5 exd5 Nf6 d4 Nxd5 Nf3",
            "e4 d6 d4 Nf6 Nc3 g6 f4 Bg7",
            "e4 d6 d4 Nf6 Nc3 g6 Be3 Bg7",
            "e4 g6 d4 Bg7 Nc3 d6 f4 Nf6",
            "e4 g6 d4 Bg7 Nf3 d6 c4",
            "e4 Nf6 e5 Nd5 d4 d6 Nf3 dxe5",
            "e4 Nf6 e5 Nd5 c4 Nb6 d4 d6",
            "d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7",
            "d4 d5 c4 e6 Nc3 Nf6 Nf3 Be7",
            "d4 d5 c4 e6 Nc3 c5 cxd5 exd5",
            "d4 d5 c4 c6 Nf3 Nf6 Nc3 dxc4",
            "d4 d5 c4 c6 Nc3 Nf6 Nf3 Bf5",
            "d4 d5 c4 dxc4 Nf3 Nf6 e3 e6",
            "d4 d5 c4 dxc4 Nf3 Nf6 e3 Be7",
            "d4 d5 Nf3 Nf6 c4 e6 Nc3",
            "d4 d5 Nf3 Nf6 Bf4 e6 e3 c5",
            "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 Nf3 O-O",
            "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 f3 O-O",
            "d4 Nf6 c4 g6 Nc3 d5 cxd5 Nxd5",
            "d4 Nf6 c4 e6 Nc3 Bb4 e3 O-O",
            "d4 Nf6 c4 e6 Nc3 Bb4 Qc2 O-O",
            "d4 Nf6 c4 e6 Nf3 b6 g3 Bb7",
            "d4 Nf6 c4 e6 g3 d5 Bg2 Be7",
            "d4 Nf6 c4 c5 d5 e6 Nc3 exd5",
            "d4 Nf6 c4 c5 d5 b5 cxb5 a6",
            "d4 Nf6 c4 d5 cxd5 Nxd5 Nf3",
            "d4 f5 g3 Nf6 Bg2 g6 Nf3 Bg7",
            "d4 f5 Nf3 Nf6 g3 g6 Bg2 Bg7",
            "d4 e6 c4 Nf6 Nc3 Bb4 e3",
            "d4 e6 c4 f5 g3 Nf6 Bg2",
            "d4 c5 d5 Nf6 Nc3 e6 e4 exd5",
            "c4 e5 Nc3 Nf6 Nf3 Nc6 g3 d5",
            "c4 e5 Nc3 Nc6 g3 g6 Bg2 Bg7",
            "c4 c5 Nf3 Nf6 Nc3 Nc6 g3",
            "c4 c5 Nf3 Nf6 d4 cxd4 Nxd4",
            "c4 Nf6 Nc3 e6 Nf3 d5 d4 Be7",
            "c4 Nf6 Nc3 e6 e4 d5 e5 d4",
            "c4 Nf6 Nc3 g6 e4 d6 d4 Bg7",
            "c4 g6 Nc3 Bg7 e4 d6 d4 Nf6",
            "Nf3 d5 g3 Nf6 Bg2 e6 O-O Be7",
            "Nf3 d5 g3 c5 Bg2 Nc6 O-O e6",
            "Nf3 Nf6 c4 e6 Nc3 d5 d4 Be7",
            "Nf3 Nf6 g3 g6 Bg2 Bg7 O-O O-O",
            "Nf3 d5 d4 Nf6 c4 e6 Nc3",
            "b3 e5 Bb2 Nc6 e3 Nf6 Bb5 Bd6",
            "f4 d5 Nf3 Nf6 e3 g6 Be2 Bg7"
        )

        val out = HashSet<String>(2048)
        val start = Board()
        out.add(epd(start.fen))

        for (line in lines) {
            try {
                val ml = MoveList()
                ml.loadFromSan(line)
                val b = Board()
                for (m in ml) {
                    try { b.doMove(m) } catch (_: Exception) { break }
                    out.add(epd(b.fen))
                }
            } catch (_: Exception) {}
        }

        val firstMoves = listOf("e4", "d4", "c4", "Nf3")
        for (first in firstMoves) {
            try {
                val b0 = Board()
                val ml0 = MoveList().apply { loadFromSan(first) }
                if (ml0.isEmpty()) continue
                b0.doMove(ml0[0])
                out.add(epd(b0.fen))
                for (bm1 in b0.legalMoves()) {
                    val b1 = Board().apply { loadFromFen(b0.fen) }
                    b1.doMove(bm1)
                    out.add(epd(b1.fen))
                    for (wm2 in b1.legalMoves()) {
                        val b2 = Board().apply { loadFromFen(b1.fen) }
                        b2.doMove(wm2)
                        out.add(epd(b2.fen))
                        for (bm2 in b2.legalMoves()) {
                            val b3 = Board().apply { loadFromFen(b2.fen) }
                            b3.doMove(bm2)
                            out.add(epd(b3.fen))
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return out
    }
}

object AccuracyCalculator {
    fun perMoveFromEp(epBefore: Double, epAfter: Double): Double {
        val dropPct = max(0.0, (epBefore - epAfter) * 100.0)
        if (dropPct <= 0.0) return 100.0
        if (dropPct >= 46.5) return 0.0
        val base = 1.0 - (dropPct / 46.5)
        return (100.0 * base.pow(4.5)).coerceIn(0.0, 100.0)
    }

        private const val EXP_SCALE = 103.1668
    private const val EXP_DECAY = 0.079
    private const val EXP_OFFSET = 3.1669
    private const val POWER_FLOOR = 8.0
    private const val POWER_MEAN_P = 0.65
        private const val LENGTH_REF_MOVES = 35.0
    private const val LENGTH_SCALE = 1.02
    private const val LENGTH_ALPHA = 0.40
    

    fun perMoveFromLoss(loss: Double): Double {
        val dropPct = max(0.0, loss * 100.0)
        if (dropPct <= 0.0) return 100.0
        return (EXP_SCALE * exp(-EXP_DECAY * dropPct) - EXP_OFFSET).coerceIn(0.0, 100.0)
    }

    fun perMove(evalBeforeCp: Int, evalAfterCp: Int, rating: Int? = null): Double {
        val b = WinProbability.fromEvalAcc(evalBeforeCp)
        val a = WinProbability.fromEvalAcc(evalAfterCp)
        return perMoveFromEp(b, a)
    }

    fun perMove(evalBeforeCp: Int?, mateBefore: Int?, evalAfterCp: Int?, mateAfter: Int?, rating: Int? = null): Double {
        val b = WinProbability.fromEvalAcc(evalBeforeCp, mateBefore)
        val a = WinProbability.fromEvalAcc(evalAfterCp, mateAfter)
        return perMoveFromEp(b, a)
    }

    fun gameAccuracyForSide(allAnalyses: List<MoveAnalysis>, whiteSide: Boolean): Double {
        if (allAnalyses.isEmpty()) return 0.0
        val sideMoves = allAnalyses.filter { (it.ply % 2 == 1) == whiteSide }
        if (sideMoves.none { it.isAnalyzed }) return 0.0
        val counted = sideMoves.filter { it.isAnalyzed && !it.isBookMove && !it.isForcedMove }
        if (counted.isEmpty()) return 100.0
        
        val sum = counted.sumOf { max(it.accuracy, POWER_FLOOR).pow(POWER_MEAN_P) }
        val mean = sum / counted.size
                val raw = mean.pow(1.0 / POWER_MEAN_P).coerceIn(0.0, 100.0)
        val lengthFactor = (counted.size.toDouble() / LENGTH_REF_MOVES).pow(LENGTH_ALPHA)
        return (100.0 - (100.0 - raw) * LENGTH_SCALE * lengthFactor).coerceIn(0.0, 100.0)

    }

    fun gameAccuracy(moves: List<MoveAnalysis>, rating: Int? = null): Double {
        val wrapped = moves.mapIndexed { idx, m -> m.copy(ply = idx + 1) }
        return gameAccuracyForSide(wrapped, whiteSide = true)
    }

    fun acpl(moves: List<MoveAnalysis>): Double {
        val analyzed = moves.filter { it.isAnalyzed }
        if (analyzed.isEmpty()) return 0.0
        val counted = analyzed.filter { !it.isBookMove && !it.isForcedMove }
        val source = if (counted.isNotEmpty()) counted else analyzed
        return source.map { it.cpLoss.coerceIn(0, 1000).toDouble() }.average()
    }
}

object MoveClassifier {
    const val T_EXCELLENT = 0.025
    const val T_GOOD = 0.042
    const val T_INACCURACY = 0.065
    const val T_MISTAKE = 0.200

    fun classify(
        evalBeforeCp: Int?,
        evalAfterCp: Int?,
        isBestMove: Boolean,
        isBookMove: Boolean = false,
        isMissCandidate: Boolean = false,
        rating: Int? = null
    ): MoveClassification {
        if (isBookMove) return MoveClassification.BOOK
        if (isBestMove) return MoveClassification.BEST
        if (isMissCandidate) return MoveClassification.MISS
        val loss = WinProbability.loss(evalBeforeCp ?: 0, evalAfterCp ?: 0)
        return when {
            loss <= T_EXCELLENT -> MoveClassification.EXCELLENT
            loss <= T_GOOD -> MoveClassification.GOOD
            loss <= T_INACCURACY -> MoveClassification.INACCURACY
            loss <= T_MISTAKE -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }
    }
}

object RatingEstimator {
    private const val MIN_RATING = 100
    private const val MAX_RATING = 3200
    private const val DEFAULT_ANCHOR = 1200.0
    private const val PLAYER_WEIGHT = 0.60
    private const val OPPONENT_WEIGHT = 0.40
    private const val BASE_ACC_CENTER = 80.0
    private const val RATING_PER_ACC_POINT = 44.0
    private const val WIN_BONUS = 150.0
    private const val LOSS_PENALTY = -150.0
    private const val BLUNDER_PENALTY = 120.0
    private const val MISS_PENALTY = 35.0
    private const val MAX_DELTA_FROM_ELO = 850.0

    fun estimate(
        accuracy: Double,
        counts: Map<MoveClassification, Int>,
        won: Boolean,
        lost: Boolean,
        opponentRating: Int? = null,
        playerRating: Int? = null
    ): Int {
        val anchor: Double = when {
            playerRating != null && playerRating > 0 && opponentRating != null && opponentRating > 0 ->
                PLAYER_WEIGHT * playerRating + OPPONENT_WEIGHT * opponentRating
            playerRating != null && playerRating > 0 -> playerRating.toDouble()
            opponentRating != null && opponentRating > 0 -> opponentRating.toDouble()
            else -> DEFAULT_ANCHOR
        }
        val resultShift: Double = when {
            won -> WIN_BONUS
            lost -> LOSS_PENALTY
            else -> 0.0
        }
        val blunders = counts[MoveClassification.BLUNDER] ?: 0
        val misses = counts[MoveClassification.MISS] ?: 0
        val movePenalty = (blunders * BLUNDER_PENALTY) + (misses * MISS_PENALTY)
        val accShift: Double = (accuracy - BASE_ACC_CENTER) * RATING_PER_ACC_POINT
        val delta: Double = (accShift + resultShift - movePenalty).coerceIn(-MAX_DELTA_FROM_ELO, MAX_DELTA_FROM_ELO)
        val raw: Double = anchor + delta
        return ((raw / 50.0).roundToInt() * 50).coerceIn(MIN_RATING, MAX_RATING)
    }
}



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
            val game = holder.games.firstOrNull() ?: throw IllegalArgumentException("No game found in PGN")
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
            val timeControl = try { game.round?.event?.timeControl?.toPGNString() ?: "" } catch (_: Exception) { "" }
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
        } finally { tempFile.delete() }
    }

    fun extractMoves(pgn: String): List<String> = parse(pgn).movesSan

    fun sanToUci(sanMoves: List<String>): List<String>? {
        if (sanMoves.isEmpty()) return emptyList()
        return try {
            val moveList = MoveList()
            moveList.loadFromSan(sanMoves.joinToString(" "))
            moveList.map { it.toString() }
        } catch (_: Exception) { null }
    }
}

object FenUtils {
    fun sideToMove(fen: String): Side {
        val parts = fen.split(" ")
        return if (parts.getOrNull(1) == "b") Side.BLACK else Side.WHITE
    }

    fun fullMoveNumber(fen: String): Int = fen.split(" ").getOrNull(5)?.toIntOrNull() ?: 1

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

    fun pieceValue(piece: Piece): Int = if (piece == Piece.NONE) 0 else pieceValue(piece.pieceType)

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
                PieceType.KNIGHT -> if ((adf == 1 && adr == 2) || (adf == 2 && adr == 1)) return true
                PieceType.KING -> if (adf <= 1 && adr <= 1 && (adf + adr) > 0) return true
                PieceType.BISHOP -> if (adf == adr && adf > 0 && isPathClear(board, f, r, df, dr)) return true
                PieceType.ROOK -> if ((df == 0 || dr == 0) && adf + adr > 0 && isPathClear(board, f, r, df, dr)) return true
                PieceType.QUEEN -> {
                    val diagonal = adf == adr && adf > 0
                    val straight = (df == 0 || dr == 0) && adf + adr > 0
                    if ((diagonal || straight) && isPathClear(board, f, r, df, dr)) return true
                }
                else -> Unit
            }
        }
        return false
    }

    private fun isPathClear(board: Board, fromFile: Int, fromRank: Int, df: Int, dr: Int): Boolean {
        val stepFile = when { df > 0 -> 1; df < 0 -> -1; else -> 0 }
        val stepRank = when { dr > 0 -> 1; dr < 0 -> -1; else -> 0 }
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

object EvalGraphUtils {
    fun toWhitePerspective(analyses: List<MoveAnalysis>, smoothingWindow: Int = 1): List<EvalPoint> {
        if (analyses.isEmpty()) return emptyList()
        val raw = mutableListOf<EvalPoint>()
       raw.add(EvalPoint(ply = 0, evalCp = 0, mateIn = null, winProbWhite = 0.5))
        analyses.sortedBy { it.ply }.forEach { a ->
            val cpMover = a.evalAfterCp ?: 0
            val side = FenUtils.sideToMove(a.fenBefore)
            val whiteMate = if (side == Side.WHITE) a.mateInAfter else a.mateInAfter?.let { -it }
            val whiteCp = when {
                whiteMate != null && whiteMate > 0 -> 800
                whiteMate != null && whiteMate < 0 -> -800
                side == Side.WHITE -> cpMover
                else -> -cpMover
            }
            raw.add(EvalPoint(ply = a.ply, evalCp = whiteCp, mateIn = whiteMate,
                winProbWhite = WinProbability.fromEval(whiteCp, whiteMate)))
        }
        if (smoothingWindow <= 1 || raw.size <= 2) return raw
        return raw.mapIndexed { index, point ->
            val window = raw.subList(max(0, index - smoothingWindow / 2), min(raw.size, index + smoothingWindow / 2 + 1))
            point.copy(evalCp = window.map { it.evalCp }.average().roundToInt())
        }
    }

    fun clampForGraph(cp: Int): Int = cp.coerceIn(-500, 500)
}

class FenEvalCache(maxSize: Int = 512) {
    data class Entry(val bestMoveUci: String, val evalCp: Int, val mateIn: Int? = null)
    private val cache = LruCache<String, Entry>(maxSize)
    fun key(fen: String, depth: Int, multiPv: Int): String = "$fen|d$depth|p$multiPv"
    fun get(fen: String, depth: Int, multiPv: Int): Entry? = cache.get(key(fen, depth, multiPv))
    fun put(fen: String, depth: Int, multiPv: Int, entry: Entry) { cache.put(key(fen, depth, multiPv), entry) }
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