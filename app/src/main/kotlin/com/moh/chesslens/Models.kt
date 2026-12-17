package com.moh.chesslens

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────
//  ENUMS
// ─────────────────────────────────────────────────────────────

enum class Platform(val label: String) {
    CHESS_COM("Chess.com"),
    LICHESS("Lichess"),
    MANUAL("Manual PGN")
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

/**
 * Move quality labels, ordered from strongest to weakest.
 * Thresholds are defined in [MoveClassifier] and follow the
 * Chess.com Expected‑Points model with Lichess win‑probability
 * fallbacks for inaccuracy / mistake / blunder.
 */
enum class MoveClassification(
    val label: String,
    val symbol: String,
    val color: Color,
    val sortOrder: Int
) {
    BRILLIANT("Brilliant", "!!", Color(0xFF1B8A5A), 0),
    GREAT("Great", "!", Color(0xFF2E8B57), 1),
    BEST("Best", "★", Color(0xFF4CAF50), 2),
    GOOD("Good", "✓", Color(0xFF8BC34A), 3),
    BOOK("Book", "📖", Color(0xFF9E9E9E), 4),
    INACCURACY("Inaccuracy", "?!", Color(0xFFFFC107), 5),
    MISTAKE("Mistake", "?", Color(0xFFFF9800), 6),
    BLUNDER("Blunder", "??", Color(0xFFF44336), 7);

    companion object {
        /** All labels that are considered non‑optimal. */
        val suboptimal: List<MoveClassification> =
            listOf(INACCURACY, MISTAKE, BLUNDER)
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
    val moves: List<String> = emptyList(),       // SAN moves extracted from PGN
    val analysis: PlayerReport? = null           // populated after review
)

// ─────────────────────────────────────────────────────────────
//  MOVE‑BY‑MOVE ANALYSIS
// ─────────────────────────────────────────────────────────────

data class MoveAnalysis(
    val ply: Int,                                // 1‑based, White=1, Black=2 …
    val moveNumber: Int,
    val san: String,
    val uci: String,
    val fenBefore: String,
    val fenAfter: String,

    // Engine evaluations in centipawns (from the perspective of the
    // side to move before the move).  mateIn is non‑null when a forced
    // mate exists;  in that case cp is set to a large sentinel.
    val evalBeforeCp: Int? = null,
    val evalAfterCp: Int? = null,
    val mateInBefore: Int? = null,
    val mateInAfter: Int? = null,

    val bestMoveUci: String? = null,
    val bestEvalCp: Int? = null,
    val bestMateIn: Int? = null,
    val alternativeMoves: List<String> = emptyList(), // MultiPV lines 2‑3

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
    val color: String,                           // "white" or "black"
    val rating: Int? = null,
    val accuracy: Double = 0.0,                  // 0‑100
    val acpl: Double = 0.0,                      // average centipawn loss
    val moveCount: Int = 0,
    val classificationCounts: Map<MoveClassification, Int> = emptyMap(),
    val evalGraph: List<EvalPoint> = emptyList(),
    val moveAnalyses: List<MoveAnalysis> = emptyList()
)

data class EvalPoint(
    val ply: Int,
    val evalCp: Int,                             // always from White’s perspective
    val mateIn: Int? = null,
    val winProbWhite: Double = 0.5               // 0.0‑1.0
)

// ─────────────────────────────────────────────────────────────
//  TRAINING / INSIGHTS (used later, kept here for completeness)
// ─────────────────────────────────────────────────────────────

data class Weakness(
    val category: String,                        // e.g. "Tactics", "Endgames"
    val description: String,
    val frequency: Int,                          // how many games it appeared in
    val averageCpLoss: Double = 0.0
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