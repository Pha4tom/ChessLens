package com.moh.chesslens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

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
            id = 1L, platform = Platform.CHESS_COM, url = "https://chess.com/game/live/1",
            pgn = "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6",
            white = "MohChess", black = "TacticsHunter",
            whiteRating = 1840, blackRating = 1810,
            result = GameResult.WHITE_WIN, timeControl = "300+3",
            date = "2026-12-15 00:00:00", moves = mockSans
        )
    }

    val sampleGames: List<ChessGame> by lazy {
        listOf(
            sampleGame,
            ChessGame(
                id = 2L, platform = Platform.LICHESS, url = "https://lichess.org/abcd1234",
                pgn = "", white = "MohChess", black = "EndgamePro",
                whiteRating = 1862, blackRating = 1895,
                result = GameResult.DRAW, timeControl = "600+0",
                date = "2026-12-14 00:00:00", moves = listOf("d4", "d5", "c4", "e6")
            ),
            ChessGame(
                id = 3L, platform = Platform.CHESS_COM, url = "https://chess.com/game/live/3",
                pgn = "", white = "BlunderKing", black = "MohChess",
                whiteRating = 1790, blackRating = 1855,
                result = GameResult.BLACK_WIN, timeControl = "180+2",
                date = "2026-12-13 00:00:00", moves = listOf("e4", "c5", "Nf3", "d6")
            )
        )
    }

    val sampleAnalyses: List<MoveAnalysis> by lazy { generateMockAnalyses() }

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
            try { board.doMove(move) } catch (_: Exception) {}
            val fenAfter = board.fen
            val san = mockSans.getOrElse(idx) { uci }

            val delta = when { ply % 14 == 0 -> 120; ply % 9 == 0 -> -90; ply % 5 == 0 -> 35; else -> 5 }
            val evalBefore = if (side == Side.WHITE) cp else -cp
            cp += if (side == Side.WHITE) delta else -delta
            val evalAfter = if (side == Side.WHITE) (evalBefore - delta) else (evalBefore + delta)

            val isBest = abs(delta) <= 10
            val cls = when {
                ply <= 4 -> MoveClassification.BOOK
                ply % 14 == 0 -> MoveClassification.BLUNDER
                ply % 9 == 0 -> MoveClassification.MISTAKE
                ply % 5 == 0 -> MoveClassification.INACCURACY
                isBest -> MoveClassification.BEST
                else -> MoveClassification.EXCELLENT
            }
            val acc = AccuracyCalculator.perMove(evalBefore, evalAfter)
            val loss = WinProbability.loss(evalBefore, evalAfter)

            result.add(MoveAnalysis(
                ply = ply, moveNumber = (ply + 1) / 2, san = san, uci = uci,
                fenBefore = fenBefore, fenAfter = fenAfter,
                evalBeforeCp = evalBefore, evalAfterCp = evalAfter,
                bestMoveUci = uci, bestEvalCp = evalBefore,
                alternativeMoves = listOf("e2e4", "d2d4"),
                classification = cls, cpLoss = abs(delta), winProbLoss = loss,
                accuracy = acc, isBestMove = isBest, isBookMove = ply <= 4
            ))
        }
        return result
    }

    fun buildReportForWhite(analyses: List<MoveAnalysis>): PlayerReport {
        val whiteMoves = analyses.filter { it.ply % 2 == 1 }
        val counts = whiteMoves.groupingBy { it.classification }.eachCount()
        val acc = AccuracyCalculator.gameAccuracyForSide(analyses, whiteSide = true)
        return PlayerReport(
            playerName = "MohChess", color = "white", rating = 1840,
            gameRating = RatingEstimator.estimate(acc, counts, won = true, lost = false),
            accuracy = acc, acpl = AccuracyCalculator.acpl(whiteMoves),
            moveCount = whiteMoves.size, classificationCounts = counts,
            evalGraph = EvalGraphUtils.toWhitePerspective(analyses), moveAnalyses = analyses
        )
    }

    fun buildReportForBlack(analyses: List<MoveAnalysis>): PlayerReport {
        val blackMoves = analyses.filter { it.ply % 2 == 0 }
        val counts = blackMoves.groupingBy { it.classification }.eachCount()
        val acc = AccuracyCalculator.gameAccuracyForSide(analyses, whiteSide = false)
        return PlayerReport(
            playerName = "TacticsHunter", color = "black", rating = 1810,
            gameRating = RatingEstimator.estimate(acc, counts, won = false, lost = true),
            accuracy = acc, acpl = AccuracyCalculator.acpl(blackMoves),
            moveCount = blackMoves.size, classificationCounts = counts,
            evalGraph = EvalGraphUtils.toWhitePerspective(analyses), moveAnalyses = analyses
        )
    }
}

@Composable
fun BrandLogo(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).background(ChessLensTheme.Gold.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(ChessLensIcons.Knight, contentDescription = null, tint = ChessLensTheme.Gold, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text("ChessLens ", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        Text("Coach", color = ChessLensTheme.Gold, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
    }
}

@Composable
fun HomeScreen(
    username: String, onUsernameChange: (String) -> Unit,
    selectedPlatform: Platform, onPlatformSelect: (Platform) -> Unit,
    onPgnSubmit: (String) -> Unit, onOpenSampleReview: () -> Unit,
    onFetchGames: () -> Unit = {}, onOpenInsights: () -> Unit = {},
    isLoading: Boolean = false, statusMessage: String? = null
) {
    var pgnInput by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf(selectedPlatform) }
    LaunchedEffect(selectedPlatform) { selectedTab = selectedPlatform }

    Column(
        modifier = Modifier.fillMaxSize().background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BrandLogo()
            Surface(color = ChessLensTheme.Gold, shape = RoundedCornerShape(10.dp), modifier = Modifier.clickable { onOpenInsights() }) {
                Text("Coach Plan", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text("CHESSLENS ", color = ChessLensTheme.TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text("GAME REVIEW", color = ChessLensTheme.Gold, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text("See your brilliant moves and your blunders.", color = ChessLensTheme.TextSecondary, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))

        Surface(
            color = ChessLensTheme.Surface, shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline), modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(ChessLensTheme.SurfaceVariant).padding(4.dp)
                ) {
                    Platform.entries.forEach { platform ->
                        val active = platform == selectedTab
                        Box(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                                .background(if (active) ChessLensTheme.Surface else Color.Transparent)
                                .clickable { selectedTab = platform; onPlatformSelect(platform) }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(platform.label,
                                color = if (active) ChessLensTheme.TextPrimary else ChessLensTheme.TextSecondary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                if (selectedTab == Platform.MANUAL) {
                    OutlinedTextField(
                        value = pgnInput, onValueChange = { pgnInput = it },
                        placeholder = { Text("Paste PGN here (1. e4 e5 2. Nf3 ...)") },
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChessLensTheme.Gold,
                            unfocusedBorderColor = ChessLensTheme.Outline,
                            focusedTextColor = ChessLensTheme.TextPrimary,
                            unfocusedTextColor = ChessLensTheme.TextPrimary
                        )
                    )
                } else {
                    OutlinedTextField(
                        value = username, onValueChange = onUsernameChange,
                        placeholder = { Text("Enter ${selectedTab.label} username", color = ChessLensTheme.TextSecondary.copy(alpha = 0.7f)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChessLensTheme.Gold,
                            unfocusedBorderColor = ChessLensTheme.Outline,
                            focusedTextColor = ChessLensTheme.TextPrimary,
                            unfocusedTextColor = ChessLensTheme.TextPrimary
                        )
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (selectedTab == Platform.MANUAL) {
                            if (pgnInput.isNotBlank()) onPgnSubmit(pgnInput)
                        } else onFetchGames()
                    },
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Gold, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text(
                        text = when { isLoading -> "Loading…"; selectedTab == Platform.MANUAL -> "Review my PGN"; else -> "Review my games" },
                        fontWeight = FontWeight.ExtraBold, fontSize = 15.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusMessage?.takeIf { it.isNotBlank() } ?: "Offline Stockfish engine on your device. No account needed.",
                    color = ChessLensTheme.TextSecondary, fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        Surface(
            color = ChessLensTheme.Surface, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth().clickable { onOpenInsights() }
        ) {
            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(42.dp).clip(CircleShape).background(ChessLensTheme.Gold.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(ChessLensIcons.Knight, contentDescription = null, tint = ChessLensTheme.Gold, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Get a plan from your games", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("What costs you the most, and how to fix it.", color = ChessLensTheme.TextSecondary, fontSize = 12.sp)
                }
                Text("→", color = ChessLensTheme.Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onOpenSampleReview, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline), modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open Sample Game Review", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(20.dp))
        Text("About ChessLens Review", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Text("Stockfish runs locally on your tablet and checks every move of the game, usually in seconds.",
            color = ChessLensTheme.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(10.dp))
        Text("What you get", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
        Text("Your accuracy, every move graded from Brilliant to Blunder, best alternatives, and your recurring mistakes to replay on the board.",
            color = ChessLensTheme.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
fun GamesListScreen(
    games: List<ChessGame>,
    summaries: Map<Long, GameSummary> = emptyMap(),
    playerName: String,
    onSelectGame: (ChessGame) -> Unit,
    onRefresh: () -> Unit,
    pinnedGames: List<ChessGame> = emptyList(),
    pinnedIds: Set<Long> = emptySet(),
    onTogglePin: (ChessGame) -> Unit = {}
) {
    var filter by remember { mutableStateOf("All") }
    val filters = listOf("All", "Bullet", "Blitz", "Rapid")
    val filtered = remember(games, filter) {
        if (filter == "All") games else games.filter { classifySpeed(it.timeControl) == filter }
    }
    val dateGroups = remember(filtered, pinnedGames) {
        val shownAsPinned = pinnedGames.map { it.id }.toSet()
        filtered.filterNot { it.id in shownAsPinned }.groupBy { dateGroupKey(it.date) }.toSortedMap(compareByDescending { it })
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ChessLensTheme.Background).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(ChessLensTheme.SurfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(playerName.take(1).uppercase().ifBlank { "P" },
                        color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(playerName.ifBlank { "Player" }, color = ChessLensTheme.TextPrimary,
                        fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    val avgRating = games.mapNotNull { g ->
                        when {
                            g.white.equals(playerName, ignoreCase = true) -> g.whiteRating
                            g.black.equals(playerName, ignoreCase = true) -> g.blackRating
                            else -> g.whiteRating
                        }
                    }.average().takeIf { !it.isNaN() }?.roundToInt()
                    Text("Chess.com • ${avgRating ?: "—"}",
                        color = ChessLensTheme.TextSecondary, fontSize = 12.sp)
                }
                Surface(
                    color = ChessLensTheme.SurfaceVariant, shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clickable { onRefresh() }
                ) {
                    Text("Refresh", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                games.take(16).forEach { g ->
                    val isPlayerWhite = g.white.equals(playerName, ignoreCase = true)
                    val color = when {
                        g.result == GameResult.DRAW -> ChessLensTheme.Draw
                        g.result == GameResult.WHITE_WIN -> if (isPlayerWhite) ChessLensTheme.WhiteWin else ChessLensTheme.BlackWin
                        g.result == GameResult.BLACK_WIN -> if (!isPlayerWhite) ChessLensTheme.WhiteWin else ChessLensTheme.BlackWin
                        else -> ChessLensTheme.Draw
                    }
                    Box(modifier = Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(ChessLensTheme.Surface).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                filters.forEach { f ->
                    val active = f == filter
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (active) ChessLensTheme.SurfaceVariant else Color.Transparent)
                            .clickable { filter = f }.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(f, color = if (active) ChessLensTheme.TextPrimary else ChessLensTheme.TextSecondary,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp)
                    }
                }
            }
        }

        val knownGroups = dateGroups.filterKeys { it != "Unknown" && it.length >= 10 }
        val unknownGames = dateGroups["Unknown"].orEmpty()

        if (pinnedGames.isNotEmpty()) {
            item {
                Text("★ Pinned", color = ChessLensTheme.Gold,
                    fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            }
            items(pinnedGames, key = { it.id }) { game ->
                GameRowCard(
                    game = game,
                    playerName = playerName,
                    summary = summaries[game.id],
                    onClick = { onSelectGame(game) },
                    isPinned = game.id in pinnedIds,
                    onTogglePin = { onTogglePin(game) }
                )
            }
        }

        knownGroups.forEach { (dateKey, dateGames) ->
            item {
                Text(formatDateHeader(dateKey), color = ChessLensTheme.TextSecondary,
                    fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            }
            items(dateGames.sortedByDescending { it.date }, key = { it.id }) { game ->
                GameRowCard(
                    game = game,
                    playerName = playerName,
                    summary = summaries[game.id],
                    onClick = { onSelectGame(game) },
                    isPinned = game.id in pinnedIds,
                    onTogglePin = { onTogglePin(game) }
                )
            }
        }
        if (unknownGames.isNotEmpty()) {
            item {
                Text("Recent", color = ChessLensTheme.TextSecondary,
                    fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            }
            items(unknownGames, key = { it.id }) { game ->
                GameRowCard(
                    game = game,
                    playerName = playerName,
                    summary = summaries[game.id],
                    onClick = { onSelectGame(game) },
                    isPinned = game.id in pinnedIds,
                    onTogglePin = { onTogglePin(game) }
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

private fun dateGroupKey(raw: String): String {
    val s = raw.trim()
    return when {
        s.length >= 10 && s[4] == '-' -> s.substring(0, 10)
        s.length >= 10 && s[4] == '.' -> s.substring(0, 10).replace('.', '-')
        else -> "Unknown"
    }
}

private fun formatDateHeader(dateKey: String): String {
    return try {
        if (dateKey.length == 10 && dateKey[4] == '-') {
            val date = LocalDate.parse(dateKey, DateTimeFormatter.ISO_LOCAL_DATE)
            val today = LocalDate.now()
            val yesterday = today.minusDays(1)
            when (date) {
                today -> "Today"
                yesterday -> "Yesterday"
                else -> date.format(DateTimeFormatter.ofPattern("yyyy.MM.dd"))
            }
        } else dateKey
    } catch (_: Exception) { dateKey }
}

private fun classifySpeed(timeControl: String): String {
    val s = timeControl.trim().lowercase()
    if (s.isBlank()) return "Rapid"
    if (s == "bullet") return "Bullet"
    if (s == "blitz") return "Blitz"
    if (s == "rapid" || s == "classical") return "Rapid"
    if (s == "correspondence" || s.contains("/")) return "Daily"
    val base = s.substringBefore('+').substringBefore('-').toIntOrNull() ?: return "Rapid"
    return when { base < 180 -> "Bullet"; base < 600 -> "Blitz"; else -> "Rapid" }
}

private fun formatTimeControl(tc: String): String {
    val s = tc.trim()
    if (s.isBlank()) return "Rapid"
    if (s.contains("/")) return "Daily"
    if (s.equals("bullet", true) || s.equals("blitz", true) || s.equals("rapid", true) ||
        s.equals("classical", true) || s.equals("correspondence", true)) return s.replaceFirstChar { it.uppercase() }
    val parts = s.split("+")
    val base = parts.getOrNull(0)?.toIntOrNull()
    val inc = parts.getOrNull(1)?.toIntOrNull()
    if (base != null) {
        val mins = base / 60.0
        val minsStr = if (mins % 1.0 == 0.0) mins.toInt().toString() else "%.1f".format(mins)
        return if (inc != null && inc > 0) "$minsStr+$inc min" else "$minsStr min"
    }
    return s
}

@Composable
private fun AccuracyChip(label: String, acc: Double, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.75f))
    ) {
        Text(
            text = "$label ${Formatters.accuracy(acc)}",
            color = color,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun GameRowCard(
    game: ChessGame,
    playerName: String,
    summary: GameSummary?,
    onClick: () -> Unit,
    isPinned: Boolean,
    onTogglePin: () -> Unit
) {
    val isPlayerWhite = game.white.equals(playerName, ignoreCase = true)
    val isPlayerBlack = game.black.equals(playerName, ignoreCase = true)
    val (badgeLetter, badgeColor) = when {
        game.result == GameResult.DRAW -> "D" to ChessLensTheme.Draw
        isPlayerWhite -> if (game.result == GameResult.WHITE_WIN) "W" to ChessLensTheme.WhiteWin else "L" to ChessLensTheme.BlackWin
        isPlayerBlack -> if (game.result == GameResult.BLACK_WIN) "W" to ChessLensTheme.WhiteWin else "L" to ChessLensTheme.BlackWin
        else -> when (game.result) {
            GameResult.WHITE_WIN -> "W" to ChessLensTheme.WhiteWin
            GameResult.BLACK_WIN -> "L" to ChessLensTheme.BlackWin
            else -> "?" to ChessLensTheme.Draw
        }
    }

    Surface(
        color = ChessLensTheme.Surface, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ChessLensTheme.Outline),
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Text(badgeLetter, color = Color.Black, fontWeight = FontWeight.Black, fontSize = 14.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (game.white.isNotBlank()) "${game.white} vs ${game.black}" else "Imported Game",
                    color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text("${formatTimeControl(game.timeControl)} • ${game.platform.label}",
                    color = ChessLensTheme.TextSecondary, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable { onTogglePin() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (isPinned) "★" else "☆",
                    color = if (isPinned) ChessLensTheme.Gold else ChessLensTheme.TextSecondary,
                    fontSize = 20.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            if (summary != null && summary.analyzedPlies > 0) {
                Column(horizontalAlignment = Alignment.End) {
                    AccuracyChip("W", summary.whiteAccuracy, ChessLensTheme.Gold)
                    Spacer(Modifier.height(4.dp))
                    AccuracyChip("B", summary.blackAccuracy, ChessLensTheme.Purple)
                }
            } else {
                Surface(color = ChessLensTheme.Gold, shape = RoundedCornerShape(8.dp)) {
                    Text("Review", color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
        }
    }
}

@Composable
fun ReviewScreen(
    game: ChessGame, analyses: List<MoveAnalysis>,
    whiteReport: PlayerReport, blackReport: PlayerReport,
    isAnalyzing: Boolean = false, analyzingPly: Int = 0, analysisStatus: String? = null,
    analysisProgress: Float = 0f,
    onRunStockfish: (Int) -> Unit = {}, onCancelStockfish: () -> Unit = {}
) {
    var currentPly by remember { mutableStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val soundPlayer = remember(context) { ChessSoundPlayer(context) }
    DisposableEffect(soundPlayer) { onDispose { soundPlayer.release() } }
    var selectedDepth by remember { mutableStateOf(18) }
    var boardFlipped by remember { mutableStateOf(false) }
    var showBoardSection by remember { mutableStateOf(true) }

    val activeAnalysis = if (currentPly > 0 && currentPly <= analyses.size) analyses[currentPly - 1] else null
    val currentFen = activeAnalysis?.fenAfter
        ?: analyses.firstOrNull()?.fenBefore
        ?: "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    var exploreFen by remember { mutableStateOf<String?>(null) }
    var exploreLastMove by remember { mutableStateOf<String?>(null) }
    var selectedSquare by remember { mutableStateOf<String?>(null) }

    // `analyses` isn't filled until a review finishes, so replay the game's own moves for the live view.
    val livePositions = remember(game.id, game.pgn) {
        try {
            val sanMoves = game.moves.ifEmpty { PgnParser.extractMoves(game.pgn) }
            val moveList = MoveList().apply { loadFromSan(sanMoves.joinToString(" ")) }
            val board = Board()
            moveList.map { m ->
                board.doMove(m)
                board.fen to m.toString().lowercase()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
    val livePosition = if (isAnalyzing) livePositions.getOrNull(analyzingPly - 1) else null

    LaunchedEffect(isAnalyzing, analyzingPly) {
        if (isAnalyzing && analyzingPly > 0) {
            exploreFen = null
            exploreLastMove = null
            selectedSquare = null
            currentPly = analyzingPly.coerceIn(0, analyses.size)
        }
    }

    LaunchedEffect(currentPly) {
        exploreFen = null
        exploreLastMove = null
        selectedSquare = null
    }

    val displayedFen = exploreFen ?: livePosition?.first ?: currentFen
    val displayedLastMove = when {
        exploreFen != null -> exploreLastMove
        livePosition != null -> livePosition.second
        else -> activeAnalysis?.uci
    }
    val sideLine = exploreFen != null || livePosition != null
    val displayedBestMove = if (sideLine) null else activeAnalysis?.bestMoveUci
    val displayedClass = if (sideLine) null else activeAnalysis?.classification
    val terminationText = remember(game.id, game.pgn, game.result) {
        GameResultFormatter.describe(game.pgn, game.result, game.white, game.black)
    }

    val moveDots = remember(analyses) {
        analyses.mapNotNull { m ->
            when (m.classification) {
                MoveClassification.BRILLIANT -> m.ply to m.classification.color
                MoveClassification.GREAT -> m.ply to m.classification.color
                MoveClassification.TRICKY -> m.ply to m.classification.color
                MoveClassification.BEST -> m.ply to Color(0xFF81B64C)
                MoveClassification.EXCELLENT -> m.ply to Color(0xFF96BC4B)
                MoveClassification.INACCURACY -> m.ply to m.classification.color
                MoveClassification.MISTAKE -> m.ply to m.classification.color
                MoveClassification.MISS -> m.ply to m.classification.color
                MoveClassification.BLUNDER -> m.ply to m.classification.color
                else -> null
            }
        }
    }
    val errorMarkers = remember(analyses) {
        analyses.mapNotNull { m ->
            when (m.classification) {
                MoveClassification.BLUNDER, MoveClassification.MISS, MoveClassification.MISTAKE -> m.ply to m.classification.color
                else -> null
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BrandLogo()
            Text(
                text = "${game.white.take(12)} vs ${game.black.take(12)}",
                color = ChessLensTheme.TextSecondary, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f), textAlign = TextAlign.End
            )
        }
        Spacer(Modifier.height(12.dp))

        Surface(
            color = ChessLensTheme.Surface, shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline), modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                EvalGraph(points = whiteReport.evalGraph, errorMarkers = errorMarkers, moveDots = moveDots)
                Spacer(Modifier.height(14.dp))
                AccuracyReportHeader(
                    whiteName = whiteReport.playerName, whiteAccuracy = whiteReport.accuracy, whiteAcpl = whiteReport.acpl,
                    blackName = blackReport.playerName, blackAccuracy = blackReport.accuracy, blackAcpl = blackReport.acpl,
                    whiteGameRating = whiteReport.gameRating, blackGameRating = blackReport.gameRating
                )
                if (terminationText.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = ChessLensTheme.SurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            terminationText,
                            color = ChessLensTheme.Gold,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                ClassificationBreakdownTable(
                    whiteCounts = whiteReport.classificationCounts, blackCounts = blackReport.classificationCounts,
                    whiteGameRating = whiteReport.gameRating, blackGameRating = blackReport.gameRating
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        Surface(
            color = ChessLensTheme.Surface, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline), modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Stockfish Depth", color = ChessLensTheme.TextSecondary,
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(13, 16, 18).forEach { d ->
                            val sel = d == selectedDepth
                            Surface(
                                color = if (sel) ChessLensTheme.Purple else ChessLensTheme.SurfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable(enabled = !isAnalyzing) { selectedDepth = d }
                            ) {
                                Text("d$d", color = if (sel) Color.White else ChessLensTheme.TextSecondary,
                                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onRunStockfish(selectedDepth) }, enabled = !isAnalyzing,
                        colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Gold, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(if (isAnalyzing) "Analyzing…" else "Start review", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                    if (isAnalyzing) {
                        OutlinedButton(
                            onClick = onCancelStockfish, border = BorderStroke(1.dp, ChessLensTheme.Gold),
                            shape = RoundedCornerShape(12.dp), modifier = Modifier.height(48.dp)
                        ) {
                            Text("Stop", color = ChessLensTheme.Gold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (isAnalyzing || !analysisStatus.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { analysisProgress.coerceIn(0f, 1f) },
                        color = ChessLensTheme.Gold, trackColor = ChessLensTheme.SurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!analysisStatus.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(analysisStatus, color = ChessLensTheme.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Board Review", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
                if (showBoardSection) "Hide ▲" else "Show ▼",
                color = ChessLensTheme.Gold, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                modifier = Modifier.clickable { showBoardSection = !showBoardSection }
            )
        }

        if (showBoardSection) {
            Spacer(Modifier.height(8.dp))
            val evalPoint = whiteReport.evalGraph.getOrNull(currentPly)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // Eval bar (22.dp) + gap (8.dp); the square board takes the rest.
                val boardSize = maxWidth - 30.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(boardSize),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EvalBar(
                        evalCpWhite = evalPoint?.evalCp ?: 0,
                        mateInWhite = evalPoint?.mateIn,
                        flipped = boardFlipped
                    )
                    ChessBoard(
                        fen = displayedFen,
                        lastMoveUci = displayedLastMove,
                        bestMoveUci = displayedBestMove,
                        classification = displayedClass,
                        flipped = boardFlipped,
                        selectedSquare = selectedSquare,
                        onSquareClick = if (!isAnalyzing) { sq: String ->
                            try {
                                val board = Board().apply { loadFromFen(displayedFen) }
                                val piece = board.getPiece(Square.fromValue(sq.uppercase()))
                                val ownPiece = piece != Piece.NONE && piece.pieceSide == board.sideToMove
                                val from = selectedSquare
                                if (from == null) {
                                    if (ownPiece) selectedSquare = sq
                                } else if (from == sq) {
                                    selectedSquare = null
                                } else {
                                    // Promotions default to a queen.
                                    val match = board.legalMoves().firstOrNull {
                                        it.from.toString().equals(from, ignoreCase = true) &&
                                            it.to.toString().equals(sq, ignoreCase = true) &&
                                            (it.promotion == Piece.NONE || it.promotion.pieceType == PieceType.QUEEN)
                                    }
                                    if (match != null) {
                                        val ml = MoveList(displayedFen)
                                        ml.add(match)
                                        val san = ml.toSanArray().firstOrNull()
                                        board.doMove(match)
                                        exploreFen = board.fen
                                        exploreLastMove = "$from$sq".lowercase()
                                        selectedSquare = null
                                        soundPlayer.playForSan(san)
                                    } else {
                                        selectedSquare = if (ownPiece) sq else null
                                    }
                                }
                            } catch (_: Exception) {
                                selectedSquare = null
                            }
                        } else null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { currentPly = 0 }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("⏮", color = ChessLensTheme.TextPrimary)
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = {
                    if (currentPly > 0) {
                        currentPly--
                        soundPlayer.playForSan(analyses.getOrNull(currentPly - 1)?.san)
                    }
                }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("◀ Prev", color = ChessLensTheme.TextPrimary, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                val totalMoves = (analyses.size + 1) / 2
                val currentMove = (currentPly + 1) / 2
                Text(
                    if (currentPly == 0) "Start" else "$currentMove/$totalMoves",
                    color = ChessLensTheme.Gold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    if (currentPly < analyses.size) {
                        currentPly++
                        soundPlayer.playForSan(analyses.getOrNull(currentPly - 1)?.san)
                    }
                }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("Next ▶", color = ChessLensTheme.TextPrimary, fontSize = 12.sp)
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = { boardFlipped = !boardFlipped }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("⟲", color = ChessLensTheme.TextSecondary)
                }
            }
            if (exploreFen != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Exploring variation", color = ChessLensTheme.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(
                        onClick = {
                            exploreFen = null
                            exploreLastMove = null
                            selectedSquare = null
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Back to game", color = ChessLensTheme.TextPrimary, fontSize = 11.sp)
                    }
                }
            } else if (activeAnalysis != null && !isAnalyzing) {
                Spacer(Modifier.height(8.dp))
                val coachText = remember(activeAnalysis) { MoveCoach.explain(activeAnalysis) }
                if (coachText.isNotEmpty()) {
                    Surface(
                        color = ChessLensTheme.Surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, activeAnalysis.classification.color.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ClassificationBadge(classification = activeAnalysis.classification, size = 20.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "${activeAnalysis.san} • ${activeAnalysis.classification.label}",
                                        color = activeAnalysis.classification.color,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                val bestUci = activeAnalysis.bestMoveUci.orEmpty()
                                if (bestUci.length >= 4 && activeAnalysis.uci != bestUci) {
                                    Text(
                                        "Try best ▶",
                                        color = ChessLensTheme.Gold,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            try {
                                                val board = Board().apply { loadFromFen(activeAnalysis.fenBefore) }
                                                val best = board.legalMoves().firstOrNull {
                                                    it.toString().lowercase().startsWith(bestUci.lowercase())
                                                }
                                                if (best != null) {
                                                    val ml = MoveList(activeAnalysis.fenBefore)
                                                    ml.add(best)
                                                    val san = ml.toSanArray().firstOrNull()
                                                    board.doMove(best)
                                                    exploreFen = board.fen
                                                    exploreLastMove = bestUci.take(4).lowercase()
                                                    selectedSquare = null
                                                    soundPlayer.playForSan(san)
                                                }
                                            } catch (_: Exception) {}
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(coachText, color = ChessLensTheme.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Move by Move", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))

            analyses.forEachIndexed { idx, move ->
                val ply = idx + 1
                val selected = ply == currentPly
                Surface(
                    color = if (selected) ChessLensTheme.SurfaceVariant else ChessLensTheme.Surface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (selected) ChessLensTheme.Gold else ChessLensTheme.Outline),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable {
                        currentPly = ply
                        soundPlayer.playForSan(move.san)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${move.moveNumber}${if (move.ply % 2 == 1) "." else "..."} ${move.san}",
                                color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Spacer(Modifier.width(8.dp))
                            MoveBadge(classification = move.classification)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val whiteEval = if (move.ply % 2 == 1) move.evalAfterCp else move.evalAfterCp?.let { -it }
                            val whiteMate = if (move.ply % 2 == 1) move.mateInAfter else move.mateInAfter?.let { -it }
                            Text(
                                Formatters.eval(whiteEval, whiteMate),
                                color = if ((whiteEval ?: 0) >= 0) ChessLensTheme.Gold else ChessLensTheme.Purple,
                                fontSize = 11.sp, fontWeight = FontWeight.Bold
                            )
                            if (!move.isBestMove && !move.bestMoveUci.isNullOrBlank()) {
                                Text("Best: ${move.bestMoveUci}", color = ChessLensTheme.TextSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

data class OpeningStat(
    val name: String,
    val games: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val avgAccuracy: Double
)

data class InsightsSummary(
    val currentRating: Int = 0,
    val targetRating: Int = 1200,
    val gamesAnalyzed: Int = 0,
    val avgAccuracy: Double = 0.0,
    val wins: Int = 0,
    val draws: Int = 0,
    val losses: Int = 0,
    val biggestLeakTitle: String = "No analyzed games yet",
    val biggestLeakSubtitle: String = "Review at least one game to generate real insights.",
    val reportRows: List<Pair<String, Float>> = emptyList(),
    val dailyPlan: List<String> = emptyList(),
    val mistakeCount: Int = 0,
    val classificationTotals: Map<MoveClassification, Int> = emptyMap(),
    val topOpenings: List<OpeningStat> = emptyList(),
    val bestGameAcc: Double = 0.0,
    val bestGameLabel: String = "",
    val peakGameRating: Int = 0
)


@Composable
fun InsightsScreen(
    summary: InsightsSummary,
    onRefresh: () -> Unit = {},
    onOpenGames: () -> Unit = {},
    isAnalyzing: Boolean = false,
    analysisStatus: String? = null,
    analysisProgress: Float = 0f,
    onReviewAll: () -> Unit = {},
    onCancelBatch: () -> Unit = {}
) {
    val batchControls: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onReviewAll, enabled = !isAnalyzing,
                colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Gold, contentColor = Color.Black),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
            ) {
                Text(if (isAnalyzing) "Analyzing…" else "Review all games", fontWeight = FontWeight.ExtraBold)
            }
            if (isAnalyzing) {
                OutlinedButton(onClick = onCancelBatch, shape = RoundedCornerShape(12.dp)) {
                    Text("Stop", color = ChessLensTheme.Gold, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (isAnalyzing) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { analysisProgress.coerceIn(0f, 1f) },
                color = ChessLensTheme.Gold, trackColor = ChessLensTheme.SurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (!analysisStatus.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(analysisStatus, color = ChessLensTheme.TextSecondary, fontSize = 12.sp)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChessLensTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BrandLogo()
            Text(
                "Refresh",
                color = ChessLensTheme.Gold,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.clickable { onRefresh() }
            )
        }
        Spacer(Modifier.height(16.dp))

        if (summary.gamesAnalyzed == 0) {
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("No analyzed games yet", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Open a game in Games and run Stockfish review to build your report from real data.",
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onOpenGames,
                        colors = ButtonDefaults.buttonColors(containerColor = ChessLensTheme.Gold, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Go to Games", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            batchControls()
            return@Column
        }

        Surface(color = Color(0xFFF5EFE0), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(ChessLensTheme.Gold),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(ChessLensIcons.Knight, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    "Road to ${summary.targetRating} (${summary.gamesAnalyzed} ${if (summary.gamesAnalyzed == 1) "game" else "games"})",
                    color = Color.Black,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        batchControls()
        Spacer(Modifier.height(14.dp))
        RatingProgressCard(currentRating = summary.currentRating, targetRating = summary.targetRating)
        Spacer(Modifier.height(14.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Avg accuracy", color = ChessLensTheme.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("${Formatters.accuracy(summary.avgAccuracy)}%", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Black, fontSize = 26.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("W ${summary.wins}  D ${summary.draws}  L ${summary.losses}", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
            }
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Your errors", color = ChessLensTheme.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(summary.mistakeCount.toString(), color = ChessLensTheme.Gold, fontWeight = FontWeight.Black, fontSize = 26.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Mistakes, misses & blunders", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("What costs you the most", color = ChessLensTheme.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Text(summary.biggestLeakTitle, color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp)
                Spacer(Modifier.height(6.dp))
                Text(summary.biggestLeakSubtitle, color = ChessLensTheme.TextSecondary, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(14.dp))

        Surface(
            color = ChessLensTheme.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ChessLensTheme.Outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Your report", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    "From your last ${summary.gamesAnalyzed} analyzed ${if (summary.gamesAnalyzed == 1) "game" else "games"}",
                    color = ChessLensTheme.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(14.dp))
                summary.reportRows.forEach { (label, score) ->
                    val pct = (score * 100f).toInt().coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = ChessLensTheme.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1.2f))
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(ChessLensTheme.SurfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(score.coerceIn(0.05f, 1f))
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ChessLensTheme.Gold.copy(alpha = 0.85f))
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("$pct%", color = ChessLensTheme.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (summary.classificationTotals.isNotEmpty()) {
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Move totals", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "Across your last ${summary.gamesAnalyzed} analyzed ${if (summary.gamesAnalyzed == 1) "game" else "games"}",
                        color = ChessLensTheme.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    val ordered = listOf(
                        MoveClassification.BRILLIANT,
                        MoveClassification.GREAT,
                        MoveClassification.TRICKY,
                        MoveClassification.BOOK,
                        MoveClassification.BEST,
                        MoveClassification.EXCELLENT,
                        MoveClassification.GOOD,
                        MoveClassification.INACCURACY,
                        MoveClassification.MISTAKE,
                        MoveClassification.MISS,
                        MoveClassification.BLUNDER
                    )
                    ordered.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { cls ->
                                val count = summary.classificationTotals[cls] ?: 0
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ClassificationBadge(classification = cls, size = 22.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(cls.label, color = ChessLensTheme.TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Text(count.toString(), color = if (count > 0) cls.color else ChessLensTheme.TextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (summary.bestGameLabel.isNotEmpty() || summary.peakGameRating > 0) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = ChessLensTheme.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ChessLensTheme.Outline),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Best accuracy", color = ChessLensTheme.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text("${Formatters.accuracy(summary.bestGameAcc)}%", color = ChessLensTheme.Gold, fontWeight = FontWeight.Black, fontSize = 24.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(summary.bestGameLabel, color = ChessLensTheme.TextSecondary, fontSize = 11.sp, maxLines = 1)
                    }
                }
                Surface(
                    color = ChessLensTheme.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ChessLensTheme.Outline),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Peak game rating", color = ChessLensTheme.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(summary.peakGameRating.toString(), color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Black, fontSize = 24.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Highest single-game est.", color = ChessLensTheme.TextSecondary, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (summary.topOpenings.isNotEmpty()) {
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Most played openings", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    summary.topOpenings.forEach { op ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(op.name, color = ChessLensTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(
                                    "${op.games} ${if (op.games == 1) "game" else "games"}  •  W ${op.wins} D ${op.draws} L ${op.losses}",
                                    color = ChessLensTheme.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                "${Formatters.accuracy(op.avgAccuracy)}%",
                                color = ChessLensTheme.Gold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Text("حمثلاح", color = ChessLensTheme.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        summary.dailyPlan.forEach { task ->
            Surface(
                color = ChessLensTheme.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ChessLensTheme.Outline),
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            ) {
                Text(task, color = ChessLensTheme.TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
