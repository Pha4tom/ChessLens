package com.moh.chesslens

import androidx.compose.ui.graphics.Color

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
    val onColor: Color,
    val sortOrder: Int
) {
    BRILLIANT("Brilliant", "!!", Color(0xFF00C2B2), Color.White, 0),
    GREAT("Great", "!", Color(0xFF4C9EE8), Color.White, 1),
    TRICKY("Tricky", "!?", Color(0xFF9B6BF2), Color.White, 2),
    BOOK("Book", "B", Color(0xFFD0A67D), Color(0xFF1A1410), 3),
    BEST("Best", "★", Color(0xFF7CB342), Color.White, 4),
    EXCELLENT("Excellent", "✓", Color(0xFF9CCC4F), Color.White, 5),
    GOOD("Good", "✓", Color(0xFF8DA99B), Color.White, 6),
    INACCURACY("Inaccuracy", "?!", Color(0xFFFFC928), Color(0xFF1A1410), 7),
    MISTAKE("Mistake", "?", Color(0xFFF08A1C), Color(0xFF1A1410), 8),
    MISS("Miss", "✕", Color(0xFFFF6F61), Color.White, 9),
    BLUNDER("Blunder", "??", Color(0xFFEE3E33), Color.White, 10),
    UNANALYZED("Unanalyzed", "–", Color(0xFF6B7280), Color.White, 11);

    companion object {
        val suboptimal: List<MoveClassification> =
            listOf(INACCURACY, MISTAKE, MISS, BLUNDER)

        val reportOrder: List<MoveClassification> = listOf(
            BRILLIANT, GREAT, TRICKY, BOOK, BEST, EXCELLENT,
            GOOD, INACCURACY, MISTAKE, MISS, BLUNDER
        )
    }
}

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
    val isBestMove: Boolean = false,
    val isBookMove: Boolean = false,
    val isForcedMove: Boolean = false,
    val isAnalyzed: Boolean = true
)

data class GameSummary(
    val whiteAccuracy: Double,
    val blackAccuracy: Double,
    val analyzedPlies: Int
)

data class PlayerReport(
    val playerName: String,
    val color: String,
    val rating: Int? = null,
    val gameRating: Int? = null,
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