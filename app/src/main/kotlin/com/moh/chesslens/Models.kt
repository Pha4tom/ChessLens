package com.moh.chesslens

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────
//  ENUMS
// ─────────────────────────────────────────────────────────────

enum class Platform(val label: String) {
    CHESS_COM("Chess.com"),
    LICHESS("Lichess"),
    MANUAL("PGN")
}

enum class GameResult(val pgnResult: String) {
    WHITE_WIN("1-0"),
    BLACK_WIN("0-1"),
    DRAW("1/2-1/2"),
    UNKNOWN("*");

    companion object {
        fun fromPgn(result: String): GameResult = entries
            .firstOrNull { it.pgnResult == result } ?: UNKNOWN
    }
}

enum class MoveClassification(
    val label: String,
    val symbol: String,
    val color: Color,
    val sortOrder: Int
) {
    BRILLIANT("Brilliant", "!!", Color(0xFF1BACA6), 0),
    GREAT("Great", "!", Color(0xFF5C8BB0), 1),
    BEST("Best", "★", Color(0xFF81B64C), 2),
    EXCELLENT("Excellent", "✓", Color(0xFF96BC4B), 3),
    GOOD("Good", "✓", Color(0xFF97B2A0), 4),
    BOOK("Book", "📖", Color(0xFFD5A47D), 5),
    INACCURACY("Inaccuracy", "?!", Color(0xFFF7C631), 6),
    MISTAKE("Mistake", "?", Color(0xFFE58E26), 7),
    MISS("Miss", "✕", Color(0xFFFF7769), 8),
    BLUNDER("Blunder", "??", Color(0xFFFA412D), 9);

    companion object {
        val suboptimal: List<MoveClassification> =
            listOf(INACCURACY, MISTAKE, MISS, BLUNDER)

        /** Ordered list for the Chess.com-style report table */
        val reportOrder: List<MoveClassification> = listOf(
            BRILLIANT, GREAT, BEST, EXCELLENT, GOOD, BOOK,
            INACCURACY, MISTAKE, MISS, BLUNDER
        )
    }
}

// ─────────────────────────────────────────────────────────────
//  CORE GAME MODEL
// ─────────────────────────────────────────────────────────────

data class ChessGame(
    val id: Long = 0,
    val platform: Platform,
    val url: String = "",
    val pgn: String,
    val white: String = "",
    val black: String = "",
    val whiteRating: Int? = null,
    val blackRating: Int? = null,
    val result: GameResult = GameResult.UNKNOWN,
    val timeControl: String = "",
    val date: String = "",
    val moves: List<String> = emptyList(),
    val analysis: PlayerReport? = null
)

// ─────────────────────────────────────────────────────────────
//  MOVE-BY-MOVE ANALYSIS
// ─────────────────────────────────────────────────────────────

data class MoveAnalysis(
    val ply: Int,
    val moveNumber: Int,
    val san: String,
    val uci: String,
    val fenBefore: String,
    val fenAfter: String,
    val evalBeforeCp: Int? = null,
    val evalAfterCp: Int? = null,
    val mateInBefore: Int? = null,
    val mateInAfter: Int? = null,
    val bestMoveUci: String? = null,
    val bestEvalCp: Int? = null,
    val bestMateIn: Int? = null,
    val alternativeMoves: List<String> = emptyList(),
    val classification: MoveClassification = MoveClassification.GOOD,
    val cpLoss: Int = 0,
    val winProbLoss: Double = 0.0,
    val accuracy: Double = 100.0,
    val isBestMove: Boolean = false
)

// ─────────────────────────────────────────────────────────────
//  PLAYER / GAME REPORT
// ─────────────────────────────────────────────────────────────

data class PlayerReport(
    val playerName: String,
    val color: String,
    val rating: Int? = null,
    val accuracy: Double = 0.0,
    val acpl: Double = 0.0,
    val moveCount: Int = 0,
    val classificationCounts: Map<MoveClassification, Int> = emptyMap(),
    val evalGraph: List<EvalPoint> = emptyList(),
    val moveAnalyses: List<MoveAnalysis> = emptyList()
)

data class EvalPoint(
    val ply: Int,
    val evalCp: Int,
    val mateIn: Int? = null,
    val winProbWhite: Double = 0.5
)

// ─────────────────────────────────────────────────────────────
//  TRAINING / INSIGHTS
// ─────────────────────────────────────────────────────────────

data class Weakness(
    val category: String,
    val description: String,
    val frequency: Int,
    val averageCpLoss: Double = 0.0,
    val scorePercent: Float = 0.5f
)

data class TrainingPlan(
    val weaknesses: List<Weakness> = emptyList(),
    val dailyTasks: List<String> = emptyList(),
    val projectedRating: Int? = null,
    val targetRating: Int = 2400
)

data class UserProfile(
    val username: String = "",
    val platform: Platform = Platform.CHESS_COM,
    val lichessToken: String? = null,
    val isFirstLaunch: Boolean = true
)