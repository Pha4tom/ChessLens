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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val darkColors = darkColorScheme(
                primary = ChessLensTheme.Purple,
                onPrimary = Color.White,
                secondary = ChessLensTheme.Gold,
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

    fun applyAnalyses(game: ChessGame, list: List<MoveAnalysis>) {
        analyses = list
        val whiteMoves = list.filter { it.ply % 2 == 1 }
        val blackMoves = list.filter { it.ply % 2 == 0 }

        whiteReport = PlayerReport(
            playerName = game.white.ifBlank { "White" },
            color = "white",
            rating = game.whiteRating,
            accuracy = AccuracyCalculator.gameAccuracy(whiteMoves),
            acpl = AccuracyCalculator.acpl(whiteMoves),
            moveCount = whiteMoves.size,
            classificationCounts = whiteMoves.groupingBy { it.classification }.eachCount(),
            evalGraph = EvalGraphUtils.toWhitePerspective(list),
            moveAnalyses = list
        )
        blackReport = PlayerReport(
            playerName = game.black.ifBlank { "Black" },
            color = "black",
            rating = game.blackRating,
            accuracy = AccuracyCalculator.gameAccuracy(blackMoves),
            acpl = AccuracyCalculator.acpl(blackMoves),
            moveCount = blackMoves.size,
            classificationCounts = blackMoves.groupingBy { it.classification }.eachCount(),
            evalGraph = EvalGraphUtils.toWhitePerspective(list),
            moveAnalyses = list
        )
    }

    fun openGameForReview(game: ChessGame) {
        selectedGame = game
        analysisStatus = null
        analysisProgress = 0f
        val generated = if (game.moves.isNotEmpty() || game.pgn.isNotBlank()) {
            api.buildProvisionalAnalyses(game)
        } else {
            emptyList()
        }
        val finalAnalyses = generated.ifEmpty { MockData.sampleAnalyses }
        applyAnalyses(game, finalAnalyses)
        currentTab = BottomTab.REVIEW
    }

    // Load saved profile + games on startup
    LaunchedEffect(Unit) {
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
        if (isAnalyzing) return
        scope.launch {
            isAnalyzing = true
            analysisProgress = 0f
            analysisStatus = "Starting local Stockfish…"
            try {
                val results = engine.analyzeGame(
                    game = selectedGame,
                    depth = depth,
                    onProgress = { prog ->
                        val fraction = if (prog.totalPlies > 0) {
                            prog.currentPly.toFloat() / prog.totalPlies.toFloat()
                        } else 0f
                        scope.launch(Dispatchers.Main) {
                            analysisProgress = fraction
                            analysisStatus = "Analyzing move ${prog.currentPly}/${prog.totalPlies} (${prog.latestMoveSan})"
                        }
                    }
                )
                if (results.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        db.saveMoveAnalyses(selectedGame.id, results)
                        db.markGameAnalyzed(selectedGame.id)
                    }
                    withContext(Dispatchers.Main) {
                        applyAnalyses(selectedGame, results)
                        analysisProgress = 1f
                        analysisStatus = "Done — analyzed ${results.size} plies at depth $depth"
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        analysisStatus = "No moves to analyze"
                    }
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
                                tint = if (currentTab == tab) ChessLensTheme.Purple
                                else ChessLensTheme.TextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                color = if (currentTab == tab) ChessLensTheme.Purple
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
                    isLoading = isLoading,
                    statusMessage = statusMessage
                )

                BottomTab.GAMES -> GamesListScreen(
                    games = games.ifEmpty { MockData.sampleGames },
                    onSelectGame = { game ->
                        openGameForReview(game)
                    }
                )

                BottomTab.REVIEW -> ReviewScreen(
                    game = selectedGame,
                    analyses = analyses,
                    whiteReport = whiteReport,
                    blackReport = blackReport,
                    isAnalyzing = isAnalyzing,
                    analysisStatus = analysisStatus,
                    analysisProgress = analysisProgress,
                    onRunStockfish = { depth -> runStockfishAnalysis(depth) }
                )

                BottomTab.INSIGHTS -> InsightsScreen()
            }
        }
    }
}