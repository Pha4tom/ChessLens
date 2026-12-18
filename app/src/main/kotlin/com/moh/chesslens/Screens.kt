package com.moh.chesslens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import kotlin.math.abs
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────
//  MOCK DATA
// ─────────────────────────────────────────────────────────────

object MockData {

    private val mockUci = listOf(
        "e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4", "g8f6",
        "e1g1", "f8e7", "f1e1", "b7b5", "a4b3", "d7d6", "c2c3", "e8g8",
        "h2h3", "b8d7", "d2d4", "c7c5"
    )

    private val mockSans = listOf(
        "e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6",
        "O-O", "Be7", "Re1", "b5", "Bb3", "d6", "c3", "O-O",
        "h3", "Nb8", "d4", "c5"
    )

    val sampleGame: ChessGame by lazy {
        ChessGame(
            id = 1L,
            platform = Platform.CHESS_COM,
            url = "https://chess.com/game/live/1",
            pgn = "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6",
            white = "MohChess",
            black = "TacticsHunter",
            whiteRating = 1840,
            blackRating = 1810,
            result = GameResult.WHITE_WIN,
            timeControl = "300+3",
            date = "2026.12.15",
            moves = mockSans
        )
    }

    val sampleGames: List<ChessGame> by lazy {
        listOf(
            sampleGame,
            ChessGame(
                id = 2L,
                platform = Platform.LICHESS,
                url = "https://lichess.org/abcd1234",
                pgn = "",
                white = "MohChess",
                black = "EndgamePro",
                whiteRating = 1862,
                blackRating = 1895,
                result = GameResult.DRAW,
                timeControl = "600+0",
                date = "2026.12.14",
                moves = listOf("d4", "d5", "c4", "e6")
            ),
            ChessGame(
                id = 3L,
                platform = Platform.CHESS_COM,
                url = "https://chess.com/game/live/3",
                pgn = "",
                white = "BlunderKing",
                black = "MohChess",
                whiteRating = 1790,
                blackRating = 1855,
                result = GameResult.BLACK_WIN,
                timeControl = "180+2",
                date = "2026.12.13",
                moves = listOf("e4", "c5", "Nf3", "d6")
            )
        )
    }

    val sampleAnalyses: List<MoveAnalysis> by lazy {
        generateMockAnalyses()
    }

    private fun generateMockAnalyses(): List<MoveAnalysis> {
        val result = mutableListOf<MoveAnalysis>()
        val board = Board()
        var cp = 20

        mockUci.forEachIndexed { idx, uci ->
            val ply = idx + 1
            val fenBefore = board.fen
            val side = FenUtils.sideToMove(fenBefore)
            val from = Square.valueOf(uci.take(2).uppercase())
            val to = Square.valueOf(uci.drop(2).take(2).uppercase())
            val move = Move(from, to)

            try {
                board.doMove(move)
            } catch (_: Exception) {}

            val fenAfter = board.fen
            val san = mockSans.getOrElse(idx) { uci }

            val delta = when {
                ply % 14 == 0 -> 120
                ply % 9 == 0 -> -90
                ply % 5 == 0 -> 35
                else -> 5
            }
            val evalBefore = if (side == Side.WHITE) cp else -cp
            cp += if (side == Side.WHITE) delta else -delta
            val evalAfter = if (side == Side.WHITE) (evalBefore - delta) else (evalBefore + delta)

            val cls = when {
                ply % 14 == 0 -> MoveClassification.BLUNDER
                ply % 9 == 0 -> MoveClassification.MISTAKE
                ply % 5 == 0 -> MoveClassification.INACCURACY
                ply <= 6 -> MoveClassification.BOOK
                else -> MoveClassification.BEST
            }
            val acc = AccuracyCalculator.perMove(evalBefore, evalAfter)
            val loss = WinProbability.loss(evalBefore, evalAfter)

            result.add(
                MoveAnalysis(
                    ply = ply,
                    moveNumber = (ply + 1) / 2,
                    san = san,
                    uci = uci,
                    fenBefore = fenBefore,
                    fenAfter = fenAfter,
                    evalBeforeCp = evalBefore,
                    evalAfterCp = evalAfter,
                    bestMoveUci = uci,
                    bestEvalCp = evalBefore,
                    alternativeMoves = listOf("e2e4", "d2d4"),
                    classification = cls,
                    cpLoss = abs(delta),
                    winProbLoss = loss,
                    accuracy = acc,
                    isBestMove = cls == MoveClassification.BEST
                )
            )
        }
        return result
    }

    fun buildReportForWhite(analyses: List<MoveAnalysis>): PlayerReport {
        val whiteMoves = analyses.filter { it.ply % 2 == 1 }
        return PlayerReport(
            playerName = "MohChess",
            color = "white",
            rating = 1840,
            accuracy = AccuracyCalculator.gameAccuracy(whiteMoves),
            acpl = AccuracyCalculator.acpl(whiteMoves),
            moveCount = whiteMoves.size,
            classificationCounts = whiteMoves.groupingBy { it.classification }.eachCount(),
            evalGraph = EvalGraphUtils.toWhitePerspective(analyses),
            moveAnalyses = analyses
        )
    }

    fun buildReportForBlack(analyses: List<MoveAnalysis>): PlayerReport {
        val blackMoves = analyses.filter { it.ply % 2 == 0 }
        return PlayerReport(
            playerName = "TacticsHunter",
            color = "black",
            rating = 1810,
            accuracy = AccuracyCalculator.gameAccuracy(blackMoves),
            acpl = AccuracyCalculator.acpl(blackMoves),
            moveCount = blackMoves.size,
            classificationCounts = blackMoves.groupingBy { it.classification }.eachCount(),
            evalGraph = EvalGraphUtils.toWhitePerspective(analyses),
            moveAnalyses = analyses
        )
    }
}

// ─────────────────────────────────────────────────────────────
//  HOME SCREEN
// ─────────────────────────────────────────────────────────────

@Composable
fun HomeScreen(
    username: String,
    onUsernameChange: (String) -> Unit,
    selectedPlatform: Platform,
    onPlatformSelect: (Platform) -> Unit,
    onPgnSubmit: (String) -> Unit,
    onOpenSampleReview: () -> Unit,
    onFetchGames: () -> Unit = {},
    isLoading: Boolean = false,
    statusMessage: String? = null
) {
    var pgnInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            text = "ChessLens",
            color = ChessLensTheme.Purple,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Offline Game Review & Daily Coach",
            color = ChessLensTheme.TextSecondary,
            fontSize = 14.sp
        )

        Spacer(Modifier.height(20.dp))

        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Player Account",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    label = { Text("Chess.com / Lichess Username") },
                    placeholder = {
                        Text(
                            text = "Type username…",
                            color = ChessLensTheme.TextSecondary.copy(alpha = 0.55f)
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ChessLensTheme.Purple,
                        unfocusedBorderColor = ChessLensTheme.Outline,
                        focusedTextColor = ChessLensTheme.TextPrimary,
                        unfocusedTextColor = ChessLensTheme.TextPrimary,
                        focusedLabelColor = ChessLensTheme.Purple,
                        unfocusedLabelColor = ChessLensTheme.TextSecondary
                    )
                )

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Platform.entries.forEach { platform ->
                        val selected = platform == selectedPlatform
                        Surface(
                            color = if (selected) ChessLensTheme.Purple
                            else ChessLensTheme.SurfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable { onPlatformSelect(platform) }
                        ) {
                            Text(
                                text = platform.label,
                                color = if (selected) Color.White
                                else ChessLensTheme.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onFetchGames,
                    enabled = !isLoading && selectedPlatform != Platform.MANUAL,
                    colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Purple),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isLoading) "Fetching…" else "Fetch Last 30 Games",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!statusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = statusMessage,
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Paste Raw PGN",
                    color = ChessLensTheme.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pgnInput,
                    onValueChange = { pgnInput = it },
                    placeholder = { Text("1. e4 e5 2. Nf3 Nc6 ...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ChessLensTheme.Purple,
                        unfocusedBorderColor = ChessLensTheme.Outline,
                        focusedTextColor = ChessLensTheme.TextPrimary,
                        unfocusedTextColor = ChessLensTheme.TextPrimary
                    )
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { if (pgnInput.isNotBlank()) onPgnSubmit(pgnInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Purple),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Load PGN into Review", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onOpenSampleReview,
            colors = ButtonDefaults.buttonColors(
                containerColor = ChessLensTheme.Gold,
                contentColor = Color.Black
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open Sample Game Review", fontWeight = FontWeight.Bold)
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  GAMES LIST SCREEN
// ─────────────────────────────────────────────────────────────

@Composable
fun GamesListScreen(
    games: List<ChessGame>,
    onSelectGame: (ChessGame) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChessLensTheme.Background)
            .padding(16.dp)
    ) {
        Text(
            text = "Recent Games",
            color = ChessLensTheme.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(games, key = { it.id }) { game ->
                Surface(
                    color = ChessLensTheme.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ChessLensTheme.Outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectGame(game) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${game.white} (${game.whiteRating ?: "?"}) vs ${game.black} (${game.blackRating ?: "?"})",
                                color = ChessLensTheme.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = game.platform.label,
                                color = ChessLensTheme.Purple,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${game.result.readable()} • ${game.timeControl}",
                                color = ChessLensTheme.TextSecondary,
                                fontSize = 12.sp
                            )
                            Text(
                                text = game.date,
                                color = ChessLensTheme.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  REVIEW SCREEN (with Stockfish analysis trigger + progress)
// ─────────────────────────────────────────────────────────────

@Composable
fun ReviewScreen(
    game: ChessGame,
    analyses: List<MoveAnalysis>,
    whiteReport: PlayerReport,
    blackReport: PlayerReport,
    isAnalyzing: Boolean = false,
    analysisStatus: String? = null,
    analysisProgress: Float = 0f,
    onRunStockfish: (Int) -> Unit = {}
) {
    var currentPly by remember { mutableStateOf(0) }
    var selectedDepth by remember { mutableStateOf(12) }

    val activeAnalysis = if (currentPly > 0 && currentPly <= analyses.size) {
        analyses[currentPly - 1]
    } else null

    val currentFen = activeAnalysis?.fenAfter
        ?: analyses.firstOrNull()?.fenBefore
        ?: "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        Text(
            text = "${game.white} vs ${game.black}",
            color = ChessLensTheme.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "${game.result.readable()} • ${game.date} • ${game.platform.label}",
            color = ChessLensTheme.TextSecondary,
            fontSize = 12.sp
        )

        Spacer(Modifier.height(10.dp))

        // Stockfish analysis bar
        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Local Stockfish",
                        color = ChessLensTheme.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(12, 16, 18).forEach { d ->
                            val sel = d == selectedDepth
                            Surface(
                                color = if (sel) ChessLensTheme.Purple
                                else ChessLensTheme.SurfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable(enabled = !isAnalyzing) {
                                    selectedDepth = d
                                }
                            ) {
                                Text(
                                    text = "d$d",
                                    color = if (sel) Color.White else ChessLensTheme.TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onRunStockfish(selectedDepth) },
                    enabled = !isAnalyzing,
                    colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Purple),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isAnalyzing) "Analyzing…" else "Analyze Game with Stockfish (Depth $selectedDepth)",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (isAnalyzing || !analysisStatus.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { analysisProgress.coerceIn(0f, 1f) },
                        color = ChessLensTheme.Gold,
                        trackColor = ChessLensTheme.SurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!analysisStatus.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = analysisStatus,
                            color = ChessLensTheme.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        ChessBoard(
            fen = currentFen,
            lastMoveUci = activeAnalysis?.uci
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { if (currentPly > 0) currentPly = 0 }) {
                Text("⏮", color = ChessLensTheme.TextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { if (currentPly > 0) currentPly-- }) {
                Text("◀ Prev", color = ChessLensTheme.TextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (currentPly == 0) "Start" else "Move $currentPly/${analyses.size}",
                color = ChessLensTheme.Gold,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { if (currentPly < analyses.size) currentPly++ }) {
                Text("Next ▶", color = ChessLensTheme.TextPrimary)
            }
        }

        Spacer(Modifier.height(14.dp))

        AccuracyCard(
            whiteName = whiteReport.playerName,
            whiteAccuracy = whiteReport.accuracy,
            whiteAcpl = whiteReport.acpl,
            blackName = blackReport.playerName,
            blackAccuracy = blackReport.accuracy,
            blackAcpl = blackReport.acpl
        )

        Spacer(Modifier.height(14.dp))

        EvalGraph(points = whiteReport.evalGraph)

        Spacer(Modifier.height(14.dp))

        Text(
            text = "Move by Move",
            color = ChessLensTheme.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )
        Spacer(Modifier.height(8.dp))

        analyses.forEachIndexed { idx, move ->
            val ply = idx + 1
            val selected = ply == currentPly
            Surface(
                color = if (selected) ChessLensTheme.SurfaceVariant else ChessLensTheme.Surface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (selected) ChessLensTheme.Purple else ChessLensTheme.Outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { currentPly = ply }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${move.moveNumber}${if (move.ply % 2 == 1) "." else "..."} ${move.san}",
                            color = ChessLensTheme.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        MoveBadge(classification = move.classification)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val evalStr = Formatters.eval(move.evalAfterCp, move.mateInAfter)
                        Text(
                            text = evalStr,
                            color = if ((move.evalAfterCp ?: 0) >= 0) ChessLensTheme.Gold
                            else ChessLensTheme.Purple,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (!move.isBestMove && !move.bestMoveUci.isNullOrBlank()) {
                            Text(
                                text = "Best: ${move.bestMoveUci}",
                                color = ChessLensTheme.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
//  INSIGHTS SCREEN
// ─────────────────────────────────────────────────────────────

@Composable
fun InsightsScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            text = "Your Plan to 2400",
            color = ChessLensTheme.Gold,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Aggregated from your last 20 games",
            color = ChessLensTheme.TextSecondary,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(16.dp))

        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Projected Rating",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    AnimatedNumberText(
                        target = 1840f,
                        format = { "${it.roundToInt()}" },
                        color = ChessLensTheme.TextPrimary,
                        fontSize = 32
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "→ 2400 (+560)",
                        color = ChessLensTheme.Purple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(
            text = "Recurring Weaknesses",
            color = ChessLensTheme.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )
        Spacer(Modifier.height(8.dp))

        val weaknesses = listOf(
            Weakness(
                category = "Winning Positions",
                description = "You had a winning position in 17 games and won 13. Convert advantages more cleanly.",
                frequency = 17,
                averageCpLoss = 68.4
            ),
            Weakness(
                category = "Tactics",
                description = "Missed opponent knight forks in 5 games.",
                frequency = 5,
                averageCpLoss = 95.0
            ),
            Weakness(
                category = "Endgames",
                description = "Rook endgame accuracy dropped below 72% after move 35.",
                frequency = 8,
                averageCpLoss = 54.2
            )
        )

        weaknesses.forEach { w ->
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = w.category,
                            color = ChessLensTheme.Purple,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "${w.frequency} games",
                            color = ChessLensTheme.Gold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = w.description,
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(
            text = "Daily Training Plan",
            color = ChessLensTheme.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )
        Spacer(Modifier.height(8.dp))

        val tasks = listOf(
            "1. 15 min Tactics: Knight forks & pins",
            "2. Review 2 Blitz games from this week",
            "3. 10 min Endgame: Lucena & Philidor positions",
            "4. Play 1 slow 15+10 game focusing on conversion"
        )
        tasks.forEach { task ->
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
            ) {
                Text(
                    text = task,
                    color = ChessLensTheme.TextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}