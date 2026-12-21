package com.moh.chesslens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val darkColors = darkColorScheme(
                primary = ChessLensTheme.Gold,
                onPrimary = Color.Black,
                secondary = ChessLensTheme.Purple,
                background = ChessLensTheme.Background,
                surface = ChessLensTheme.Surface,
                onBackground = ChessLensTheme.TextPrimary,
                onSurface = ChessLensTheme.TextPrimary,
                outline = ChessLensTheme.Outline
            )

            MaterialTheme(colorScheme = darkColors) {
                ChessLensApp()
            }
        }
    }
}

private enum class BottomTab(val label: String, val icon: ImageVector) {
    HOME("Home", ChessLensIcons.Home),
    GAMES("Games", ChessLensIcons.Games),
    REVIEW("Review", ChessLensIcons.Review),
    INSIGHTS("Insights", ChessLensIcons.Insights)
}

@Composable
private fun ChessLensApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { DatabaseHelper(context) }
    val api = remember { ChessApiClient(context) }
    val engine = remember { StockfishEngine(context, db) }

    DisposableEffect(Unit) {
        onDispose { engine.release() }
    }

    var currentTab by remember { mutableStateOf(BottomTab.HOME) }
    var username by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf(Platform.CHESS_COM) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var games by remember { mutableStateOf<List<ChessGame>>(emptyList()) }
    var selectedGame by remember { mutableStateOf(MockData.sampleGame) }
    var analyses by remember { mutableStateOf<List<MoveAnalysis>>(MockData.sampleAnalyses) }
    var whiteReport by remember {
        mutableStateOf(MockData.buildReportForWhite(MockData.sampleAnalyses))
    }
    var blackReport by remember {
        mutableStateOf(MockData.buildReportForBlack(MockData.sampleAnalyses))
    }

    var isAnalyzing by remember { mutableStateOf(false) }
    var analysisStatus by remember { mutableStateOf<String?>(null) }
    var analysisProgress by remember { mutableStateOf(0f) }

    var insightsSummary by remember { mutableStateOf(InsightsSummary()) }

    fun recomputeInsights() {
        val analyzed = analyses
        if (analyzed.isEmpty()) return

        val mistakes = analyzed.count {
            it.classification in MoveClassification.suboptimal
        }
        val blunders = analyzed.count {
            it.classification == MoveClassification.BLUNDER ||
                    it.classification == MoveClassification.MISS
        }
        val greats = analyzed.count {
            it.classification == MoveClassification.GREAT ||
                    it.classification == MoveClassification.BRILLIANT
        }
        val avgLoss: Double = AccuracyCalculator.acpl(analyzed)
        val whiteAcc = whiteReport.accuracy
        val blackAcc = blackReport.accuracy

        val leakTitle: String
        val leakSubtitle: String
        when {
            blunders >= 2 -> {
                leakTitle = "Avoiding tactical blunders"
                leakSubtitle =
                    "You had $blunders tactical drops in this review (${Formatters.acpl(avgLoss)} ACPL). Slow down on forcing lines."
            }
            mistakes >= 3 -> {
                leakTitle = "Finishing won games"
                leakSubtitle =
                    "You had a winning advantage in multiple positions and let $mistakes mistakes slip. Convert advantages cleanly."
            }
            greats >= 4 -> {
                leakTitle = "Building on your tactical wins"
                leakSubtitle =
                    "You found $greats critical/best sequences. Keep converting small edges into winning endgames."
            }
            else -> {
                leakTitle = "Keeping your pieces safe"
                leakSubtitle =
                    "Solid accuracy (${Formatters.acpl(avgLoss)} ACPL). Focus on spotting opponent threats earlier."
            }
        }

        val safeScore = (1.0 - (avgLoss / 200.0)).toFloat().coerceIn(0.25f, 0.95f)
        val threatScore = (1f - (blunders * 0.12f)).coerceIn(0.25f, 0.92f)
        val punishScore = (0.55f + (analyzed.count {
            it.classification == MoveClassification.BEST
        } / 50f)).coerceIn(0.30f, 0.95f)
        val openingScore = (whiteAcc.toFloat() / 100f).coerceIn(0.35f, 0.95f)
        val conversionScore = (1f - (mistakes * 0.08f)).coerceIn(0.30f, 0.90f)
        val clockScore = (blackAcc.toFloat() / 100f).coerceIn(0.35f, 0.92f)

        val baseRating = selectedGame.whiteRating
            ?: selectedGame.blackRating
            ?: whiteReport.gameRating
            ?: 1099

        insightsSummary = InsightsSummary(
            currentRating = baseRating,
            biggestLeakTitle = leakTitle,
            biggestLeakSubtitle = leakSubtitle,
            reportRows = listOf(
                "Keeping your pieces safe" to safeScore,
                "Spotting their threats" to threatScore,
                "Punishing their mistakes" to punishScore,
                "The first ten moves" to openingScore,
                "Winning won games" to conversionScore,
                "The clock" to clockScore
            ),
            dailyPlan = listOf(
                "1. 15 min Tactics: punish loose pieces & missed forks",
                "2. Replay ${selectedGame.white.ifBlank { "your" }} vs ${selectedGame.black.ifBlank { "opponent" }} critical moves",
                "3. 10 min Endgame: conversion practice (Lucena / Philidor)",
                "4. Play 1 slow 15+10 game focusing on checks, captures, threats"
            ),
            mistakeCount = mistakes
        )
    }

    fun applyAnalyses(game: ChessGame, list: List<MoveAnalysis>) {
        analyses = list
        val whiteMoves = list.filter { it.ply % 2 == 1 }
        val blackMoves = list.filter { it.ply % 2 == 0 }

        val whiteCounts = whiteMoves.groupingBy { it.classification }.eachCount()
        val blackCounts = blackMoves.groupingBy { it.classification }.eachCount()

        val whiteAcc = AccuracyCalculator.gameAccuracy(
            moves = whiteMoves,
            rating = game.whiteRating ?: game.blackRating
        )
        val blackAcc = AccuracyCalculator.gameAccuracy(
            moves = blackMoves,
            rating = game.blackRating ?: game.whiteRating
        )

        val whiteWon = game.result == GameResult.WHITE_WIN
        val blackWon = game.result == GameResult.BLACK_WIN
        val whiteLost = game.result == GameResult.BLACK_WIN
        val blackLost = game.result == GameResult.WHITE_WIN

        val whiteGameRating = RatingEstimator.estimate(
            accuracy = whiteAcc,
            counts = whiteCounts,
            won = whiteWon,
            lost = whiteLost,
            opponentRating = game.blackRating
        )
        val blackGameRating = RatingEstimator.estimate(
            accuracy = blackAcc,
            counts = blackCounts,
            won = blackWon,
            lost = blackLost,
            opponentRating = game.whiteRating
        )

        whiteReport = PlayerReport(
            playerName = game.white.ifBlank { "White" },
            color = "white",
            rating = game.whiteRating,
            gameRating = whiteGameRating,
            accuracy = whiteAcc,
            acpl = AccuracyCalculator.acpl(whiteMoves),
            moveCount = whiteMoves.size,
            classificationCounts = whiteCounts,
            evalGraph = EvalGraphUtils.toWhitePerspective(list),
            moveAnalyses = list
        )
        blackReport = PlayerReport(
            playerName = game.black.ifBlank { "Black" },
            color = "black",
            rating = game.blackRating,
            gameRating = blackGameRating,
            accuracy = blackAcc,
            acpl = AccuracyCalculator.acpl(blackMoves),
            moveCount = blackMoves.size,
            classificationCounts = blackCounts,
            evalGraph = EvalGraphUtils.toWhitePerspective(list),
            moveAnalyses = list
        )
        recomputeInsights()
    }

    fun openGameForReview(game: ChessGame) {
        if (isAnalyzing) {
            engine.cancelAnalysis()
            isAnalyzing = false
        }
        selectedGame = game
        analysisStatus = null
        analysisProgress = 0f

        scope.launch {
            val savedFromDb = if (game.id > 0) {
                withContext(Dispatchers.IO) {
                    try {
                        db.getMoveAnalyses(game.id)
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            } else emptyList()

            val finalAnalyses = when {
                savedFromDb.isNotEmpty() -> {
                    analysisStatus = "Loaded saved Stockfish review (${savedFromDb.size} plies)"
                    savedFromDb
                }
                game.moves.isNotEmpty() || game.pgn.isNotBlank() -> {
                    api.buildProvisionalAnalyses(game).ifEmpty {
                        MockData.sampleAnalyses
                    }
                }
                else -> MockData.sampleAnalyses
            }
            applyAnalyses(game, finalAnalyses)
            currentTab = BottomTab.REVIEW
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                db.cleanupDatabase()
            } catch (_: Exception) {
            }
        }
        val profile = db.getUserProfile()
        if (profile.username.isNotBlank()) {
            username = profile.username
        }
        if (!profile.isFirstLaunch) {
            platform = profile.platform
        }
        val saved = db.getAllGames(50)
        if (saved.isNotEmpty()) {
            games = saved
            selectedGame = saved.first()
        }
    }

    fun fetchAndSave() {
        if (username.isBlank()) {
            statusMessage = "Enter a username first"
            return
        }
        if (platform == Platform.MANUAL) {
            statusMessage = "Pick Chess.com or Lichess to fetch games"
            return
        }

        scope.launch {
            isLoading = true
            statusMessage = "Fetching ${platform.label} games…"

            db.saveUserProfile(
                UserProfile(
                    username = username.trim(),
                    platform = platform,
                    isFirstLaunch = false
                )
            )

            val result = api.fetchGames(platform, username.trim(), limit = 30)
            result.onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    db.insertGames(fetched)
                    val fresh = db.getAllGames(50)
                    games = fresh
                    selectedGame = fresh.first()
                    statusMessage = "Loaded ${fresh.size} games from ${platform.label}"
                    currentTab = BottomTab.GAMES
                } else {
                    statusMessage = "No games found for that username"
                }
            }.onFailure { err ->
                statusMessage = "Fetch failed: ${err.message ?: "network error"}"
            }

            isLoading = false
        }
    }

    fun runStockfishAnalysis(depth: Int) {
        if (isAnalyzing) {
            engine.cancelAnalysis()
        }
        val gameToAnalyze = selectedGame
        scope.launch {
            isAnalyzing = true
            analysisProgress = 0f
            analysisStatus = if (depth <= 13) {
                "Fast pass: depth 13, 220ms/position (MultiPV 3)…"
            } else {
                "Fast pass d13 + deep pass on critical moves (depth $depth)…"
            }
            try {
                val results = engine.analyzeGame(
                    game = gameToAnalyze,
                    depth = depth,
                    playerRating = gameToAnalyze.whiteRating ?: gameToAnalyze.blackRating,
                    onProgress = { prog ->
                        val fraction = if (prog.totalPlies > 0) {
                            prog.currentPly.toFloat() / prog.totalPlies.toFloat()
                        } else 0f
                        scope.launch(Dispatchers.Main) {
                            analysisProgress = fraction
                            analysisStatus =
                                "Move ${prog.currentPly}/${prog.totalPlies} • ${prog.latestMoveSan}"
                        }
                    }
                )
                if (results.isNotEmpty()) {
                    if (gameToAnalyze.id > 0) {
                        withContext(Dispatchers.IO) {
                            try {
                                db.saveMoveAnalyses(gameToAnalyze.id, results)
                                db.markGameAnalyzed(gameToAnalyze.id)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        applyAnalyses(gameToAnalyze, results)
                        analysisProgress = 1f
                        analysisStatus = "Done — analyzed ${results.size} plies (depth $depth)"
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        analysisStatus = "No moves to analyze"
                    }
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    analysisStatus = "Analysis cancelled"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    analysisStatus = "Engine error: ${e.message ?: "unknown"}"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isAnalyzing = false
                }
            }
        }
    }

    Scaffold(
        containerColor = ChessLensTheme.Background,
        bottomBar = {
            NavigationBar(
                containerColor = ChessLensTheme.Surface,
                tonalElevation = 0.dp
            ) {
                BottomTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (currentTab == tab) ChessLensTheme.Gold
                                else ChessLensTheme.TextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                color = if (currentTab == tab) ChessLensTheme.Gold
                                else ChessLensTheme.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ChessLensTheme.Background)
                .padding(innerPadding)
        ) {
            when (currentTab) {
                BottomTab.HOME -> HomeScreen(
                    username = username,
                    onUsernameChange = { username = it },
                    selectedPlatform = platform,
                    onPlatformSelect = { platform = it },
                    onPgnSubmit = { rawPgn ->
                        scope.launch {
                            val parsedGame = api.parseManualPgn(rawPgn)
                            db.insertGames(listOf(parsedGame))
                            val fresh = db.getAllGames(50)
                            games = if (fresh.isNotEmpty()) fresh else listOf(parsedGame)
                            openGameForReview(games.first())
                        }
                    },
                    onOpenSampleReview = {
                        openGameForReview(MockData.sampleGame)
                    },
                    onFetchGames = { fetchAndSave() },
                    onOpenInsights = { currentTab = BottomTab.INSIGHTS },
                    isLoading = isLoading,
                    statusMessage = statusMessage
                )

                BottomTab.GAMES -> GamesListScreen(
                    games = games.ifEmpty { MockData.sampleGames },
                    playerName = username.ifBlank { "MohChess" },
                    onSelectGame = { game ->
                        openGameForReview(game)
                    },
                    onRefresh = { fetchAndSave() }
                )

                BottomTab.REVIEW -> ReviewScreen(
                    game = selectedGame,
                    analyses = analyses,
                    whiteReport = whiteReport,
                    blackReport = blackReport,
                    isAnalyzing = isAnalyzing,
                    analysisStatus = analysisStatus,
                    analysisProgress = analysisProgress,
                    onRunStockfish = { depth -> runStockfishAnalysis(depth) },
                    onCancelStockfish = {
                        engine.cancelAnalysis()
                        isAnalyzing = false
                    }
                )

                BottomTab.INSIGHTS -> InsightsScreen(
                    summary = insightsSummary,
                    onBackHome = { currentTab = BottomTab.HOME }
                )
            }
        }
    }
}