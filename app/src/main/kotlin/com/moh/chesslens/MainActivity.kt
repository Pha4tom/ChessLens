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
        OpeningBook.load(this)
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
            MaterialTheme(colorScheme = darkColors) { ChessLensApp() }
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

    LaunchedEffect(Unit) {
        AnalysisManager.initialize(context.applicationContext, db)
    }

    val analysisState by AnalysisManager.state.collectAsState()

    var currentTab by remember { mutableStateOf(BottomTab.HOME) }
    var username by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf(Platform.CHESS_COM) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var games by remember { mutableStateOf<List<ChessGame>>(emptyList()) }
    var selectedGame by remember { mutableStateOf(MockData.sampleGame) }
    var pinnedIds by remember { mutableStateOf(PinnedGamesStore.getPinnedIds(context)) }
    var pinnedGames by remember { mutableStateOf<List<ChessGame>>(emptyList()) }
    // Loaded by ID, so pins stay visible whichever account is active.
    LaunchedEffect(pinnedIds, games) {
        pinnedGames = pinnedIds.mapNotNull { db.getGameById(it) }.sortedByDescending { it.date }
    }
    var analyses by remember { mutableStateOf<List<MoveAnalysis>>(emptyList()) }
    var whiteReport by remember {
        mutableStateOf(PlayerReport(playerName = "White", color = "white", gameRating = 0))
    }
    var blackReport by remember {
        mutableStateOf(PlayerReport(playerName = "Black", color = "black", gameRating = 0))
    }

    var analysisStatus by remember { mutableStateOf<String?>(null) }
    var summaries by remember { mutableStateOf<Map<Long, GameSummary>>(emptyMap()) }
    var insightsSummary by remember { mutableStateOf(InsightsSummary()) }

    val isAnalyzing = analysisState.isAnalyzing
    val analysisProgress = analysisState.progress

    LaunchedEffect(analysisState.status, analysisState.isAnalyzing) {
        if (analysisState.status != null) analysisStatus = analysisState.status
    }

    fun refreshSummaries() {
        scope.launch {
            val computed = withContext(Dispatchers.IO) {
                val result = HashMap<Long, GameSummary>()
                try {
                    val ids = db.getAllAnalyzedGameIds()
                    for (id in ids) {
                        val list = try { db.getMoveAnalyses(id) } catch (_: Exception) { emptyList() }
                        if (list.isNotEmpty() && list.any { it.isAnalyzed }) {
                            result[id] = GameSummary(
                                whiteAccuracy = AccuracyCalculator.gameAccuracyForSide(list, true),
                                blackAccuracy = AccuracyCalculator.gameAccuracyForSide(list, false),
                                analyzedPlies = list.count { it.isAnalyzed }
                            )
                        }
                    }
                } catch (_: Exception) {}
                result
            }
            summaries = computed
        }
    }

    fun filterGamesForAccount(all: List<ChessGame>, user: String, activePlatform: Platform): List<ChessGame> {
        val cleanUser = user.trim().lowercase()
        if (cleanUser.isEmpty() || activePlatform == Platform.MANUAL) return all
        return all.filter { g ->
            g.platform == activePlatform &&
                (g.white.trim().lowercase() == cleanUser || g.black.trim().lowercase() == cleanUser)
        }
    }

    fun refreshInsights() {
        scope.launch {
            val ids = db.getAllAnalyzedGameIds()
            val profile = db.getUserProfile()
            val user = profile.username.trim().lowercase()
            var totalMoves = 0
            var blunders = 0
            var mistakes = 0
            var misses = 0
            var openingMoves = 0
            var openingAccSum = 0.0
            var endgameMoves = 0
            var endgameAccSum = 0.0
            var winningGames = 0
            var convertedGames = 0
            var wins = 0
            var draws = 0
            var losses = 0
            var accSum = 0.0
            var countedGames = 0
            var latestRating = 0
            val worstGames = mutableListOf<Pair<Int, String>>()
            val clsTotals = mutableMapOf<MoveClassification, Int>()
            val openingMap = mutableMapOf<String, MutableList<Pair<Double, Int>>>()
            var bestGameAcc = 0.0
            var bestGameLabel = ""
            var peakGameRating = 0
            
            for (id in ids) {
                if (countedGames == 20) break
                val g = db.getGameById(id) ?: continue
                if (filterGamesForAccount(listOf(g), profile.username, profile.platform).isEmpty()) continue
                val list = db.getMoveAnalyses(id).filter { it.isAnalyzed }
                if (list.isEmpty()) continue

                val isWhite = if (user.isNotEmpty() && g.black.trim().lowercase() == user) {
                    false
                } else {
                    true
                }
                val playerMoves = list.filter { (it.ply % 2 == 1) == isWhite && !it.isBookMove && !it.isForcedMove }
                if (playerMoves.isEmpty()) continue

                                countedGames++
                val gameAcc = AccuracyCalculator.gameAccuracyForSide(list, isWhite)
                accSum += gameAcc

                val allSideMoves = list.filter { (it.ply % 2 == 1) == isWhite }
                allSideMoves.forEach { mv ->
                    clsTotals[mv.classification] = (clsTotals[mv.classification] ?: 0) + 1
                }
                val gameLabel = "${g.white.ifBlank { "White" }} vs ${g.black.ifBlank { "Black" }}"
                if (gameAcc > bestGameAcc) {
                    bestGameAcc = gameAcc
                    bestGameLabel = gameLabel
                }
                val estCounts = allSideMoves.groupingBy { it.classification }.eachCount()
                val estGameRating = RatingEstimator.estimate(
                    accuracy = gameAcc,
                    counts = estCounts,
                    won = (isWhite && g.result == GameResult.WHITE_WIN) || (!isWhite && g.result == GameResult.BLACK_WIN),
                    lost = (isWhite && g.result == GameResult.BLACK_WIN) || (!isWhite && g.result == GameResult.WHITE_WIN),
                    opponentRating = if (isWhite) g.blackRating else g.whiteRating,
                    playerRating = if (isWhite) g.whiteRating else g.blackRating
                )
                if (estGameRating > peakGameRating) peakGameRating = estGameRating
                val opName = OpeningBook.identifyOpening(list.map { it.san })?.name ?: "Unknown Opening"
                val resCode = when {
                    (isWhite && g.result == GameResult.WHITE_WIN) || (!isWhite && g.result == GameResult.BLACK_WIN) -> 1
                    g.result == GameResult.DRAW -> 0
                    else -> -1
                }
                openingMap.getOrPut(opName) { mutableListOf() }.add(gameAcc to resCode)

                val rating = if (isWhite) g.whiteRating else g.blackRating
                if (latestRating == 0 && rating != null && rating > 0) latestRating = rating

                val won = (isWhite && g.result == GameResult.WHITE_WIN) || (!isWhite && g.result == GameResult.BLACK_WIN)
                val draw = g.result == GameResult.DRAW
                when {
                    won -> wins++
                    draw -> draws++
                    else -> losses++
                }

                val gameBlunders = playerMoves.count { it.classification == MoveClassification.BLUNDER }
                val gameMistakes = playerMoves.count { it.classification == MoveClassification.MISTAKE }
                val gameMisses = playerMoves.count { it.classification == MoveClassification.MISS }
                blunders += gameBlunders
                mistakes += gameMistakes
                misses += gameMisses
                totalMoves += playerMoves.size

                val errCount = gameBlunders + gameMistakes + gameMisses
                if (errCount > 0) {
                    worstGames.add(errCount to "${g.white.ifBlank { "White" }} vs ${g.black.ifBlank { "Black" }}")
                }

                playerMoves.filter { it.moveNumber <= 10 }.forEach {
                    openingMoves++
                    openingAccSum += it.accuracy
                }
                playerMoves.filter { it.moveNumber >= 25 }.forEach {
                    endgameMoves++
                    endgameAccSum += it.accuracy
                }

                val wasWinning = playerMoves.any {
                    (it.evalAfterCp ?: 0) >= 200 || (it.mateInAfter != null && it.mateInAfter > 0)
                }
                if (wasWinning) {
                    winningGames++
                    if (won) convertedGames++
                }
            }
            
                   if (countedGames == 0) {
                insightsSummary = InsightsSummary()
                return@launch
            }

            val currentRating = if (latestRating > 0) latestRating else 1000
            val targetRating = (((currentRating + 200) / 100) * 100).coerceAtMost(2400)
            val movesDenom = totalMoves.coerceAtLeast(1).toFloat()

            val safeScore = (1f - (blunders / movesDenom) * 8f).coerceIn(0.15f, 1f)
            val threatScore = (1f - (mistakes / movesDenom) * 4f).coerceIn(0.15f, 1f)
            val punishScore = (1f - (misses / movesDenom) * 6f).coerceIn(0.15f, 1f)
            val openingScore = if (openingMoves > 0) ((openingAccSum / openingMoves) / 100.0).toFloat().coerceIn(0.15f, 1f) else 0.7f
            val conversionScore = when {
                winningGames > 0 -> (convertedGames.toFloat() / winningGames).coerceIn(0.15f, 1f)
                endgameMoves > 0 -> ((endgameAccSum / endgameMoves) / 100.0).toFloat().coerceIn(0.15f, 1f)
                else -> 0.7f
            }

            val rows = listOf(
                "Keeping your pieces safe" to safeScore,
                "Avoiding mistakes" to threatScore,
                "Punishing their mistakes" to punishScore,
                "The first ten moves" to openingScore,
                "Winning won games" to conversionScore
            )
            val weakest = rows.minByOrNull { it.second } ?: rows.first()
            val worstGame = worstGames.maxByOrNull { it.first }?.second

            val plan = buildList {
                add("1. Focus on ${weakest.first.lowercase()} (${(weakest.second * 100).toInt()}% score)")
                if (worstGame != null) add("2. Replay critical moves from $worstGame")
                if (blunders > 0) add("3. Pause 5 seconds for checks, captures & threats before moving ($blunders blunders)")
                else add("3. Practice conversion endgames from your last $countedGames games")
                if (misses > 0) add("4. Drill 15 min tactics to spot missed wins ($misses misses)")
            }

            val topOpenings = openingMap.entries
                .sortedByDescending { it.value.size }
                .take(5)
                .map { (name, entries) ->
                    OpeningStat(
                        name = name,
                        games = entries.size,
                        wins = entries.count { it.second == 1 },
                        draws = entries.count { it.second == 0 },
                        losses = entries.count { it.second == -1 },
                        avgAccuracy = entries.map { it.first }.average()
                    )
                }

            insightsSummary = InsightsSummary(
                currentRating = currentRating,
                targetRating = targetRating,
                gamesAnalyzed = countedGames,
                avgAccuracy = accSum / countedGames,
                wins = wins,
                draws = draws,
                losses = losses,
                biggestLeakTitle = weakest.first,
                biggestLeakSubtitle = "$blunders blunders, $mistakes mistakes, and $misses misses across your moves.",
                reportRows = rows,
                dailyPlan = plan,
                mistakeCount = blunders + mistakes + misses,
                classificationTotals = clsTotals,
                topOpenings = topOpenings,
                bestGameAcc = bestGameAcc,
                bestGameLabel = bestGameLabel,
                peakGameRating = peakGameRating
            )


                
            }
        }
    

    LaunchedEffect(currentTab) {
        if (currentTab == BottomTab.INSIGHTS) refreshInsights()
    }

    fun recomputeInsights() {
        val analyzed = analyses.filter { it.isAnalyzed }
        if (analyzed.isEmpty()) return
        val mistakes = analyzed.count { it.classification in MoveClassification.suboptimal }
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
                leakSubtitle = "You had $blunders tactical drops in this review (${Formatters.acpl(avgLoss)} ACPL). Slow down on forcing lines."
            }
            mistakes >= 3 -> {
                leakTitle = "Finishing won games"
                leakSubtitle = "You had a winning advantage in multiple positions and let $mistakes mistakes slip. Convert advantages cleanly."
            }
            greats >= 4 -> {
                leakTitle = "Building on your tactical wins"
                leakSubtitle = "You found $greats critical/best sequences. Keep converting small edges into winning endgames."
            }
            else -> {
                leakTitle = "Keeping your pieces safe"
                leakSubtitle = "Solid accuracy (${Formatters.acpl(avgLoss)} ACPL). Focus on spotting opponent threats earlier."
            }
        }

        val safeScore = (1.0 - (avgLoss / 200.0)).toFloat().coerceIn(0.25f, 0.95f)
        val threatScore = (1f - (blunders * 0.12f)).coerceIn(0.25f, 0.92f)
        val punishScore = (0.55f + (analyzed.count { it.classification == MoveClassification.BEST } / 50f)).coerceIn(0.30f, 0.95f)
        val openingScore = (whiteAcc.toFloat() / 100f).coerceIn(0.35f, 0.95f)
        val conversionScore = (1f - (mistakes * 0.08f)).coerceIn(0.30f, 0.90f)
        val clockScore = (blackAcc.toFloat() / 100f).coerceIn(0.35f, 0.92f)

        val baseRating = selectedGame.whiteRating ?: selectedGame.blackRating ?: whiteReport.gameRating ?: 1099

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
        val analyzed = list.filter { it.isAnalyzed }
        val whiteMoves = analyzed.filter { it.ply % 2 == 1 }
        val blackMoves = analyzed.filter { it.ply % 2 == 0 }

        val whiteCounts = whiteMoves.groupingBy { it.classification }.eachCount()
        val blackCounts = blackMoves.groupingBy { it.classification }.eachCount()

        val whiteAcc = AccuracyCalculator.gameAccuracyForSide(list, whiteSide = true)
        val blackAcc = AccuracyCalculator.gameAccuracyForSide(list, whiteSide = false)

        val whiteWon = game.result == GameResult.WHITE_WIN
        val blackWon = game.result == GameResult.BLACK_WIN
        val whiteLost = game.result == GameResult.BLACK_WIN
        val blackLost = game.result == GameResult.WHITE_WIN

        val whiteGameRating = if (analyzed.isEmpty()) 0 else RatingEstimator.estimate(
            accuracy = whiteAcc, counts = whiteCounts, won = whiteWon, lost = whiteLost,
            opponentRating = game.blackRating, playerRating = game.whiteRating
        )
        val blackGameRating = if (analyzed.isEmpty()) 0 else RatingEstimator.estimate(
            accuracy = blackAcc, counts = blackCounts, won = blackWon, lost = blackLost,
            opponentRating = game.whiteRating, playerRating = game.blackRating
        )

        whiteReport = PlayerReport(
            playerName = game.white.ifBlank { "White" }, color = "white",
            rating = game.whiteRating, gameRating = whiteGameRating,
            accuracy = whiteAcc, acpl = AccuracyCalculator.acpl(list),
            moveCount = whiteMoves.size, classificationCounts = whiteCounts,
            evalGraph = EvalGraphUtils.toWhitePerspective(list), moveAnalyses = list
        )
        blackReport = PlayerReport(
            playerName = game.black.ifBlank { "Black" }, color = "black",
            rating = game.blackRating, gameRating = blackGameRating,
            accuracy = blackAcc, acpl = AccuracyCalculator.acpl(list),
            moveCount = blackMoves.size, classificationCounts = blackCounts,
            evalGraph = EvalGraphUtils.toWhitePerspective(list), moveAnalyses = list
        )
        if (analyzed.isNotEmpty()) refreshInsights()
    }

    fun openGameForReview(game: ChessGame) {
        // Opening a game must not kill a batch run (gameId 0).
        if (AnalysisManager.state.value.isAnalyzing && AnalysisManager.state.value.gameId != 0L) {
            AnalysisManager.cancel()
        }
        selectedGame = game
        analysisStatus = null

        scope.launch {
            val saved = if (game.id > 0) {
                withContext(Dispatchers.IO) {
                    try { db.getMoveAnalyses(game.id) } catch (_: Exception) { emptyList() }
                }
            } else emptyList()

            val finalList = if (saved.isNotEmpty()) {
                analysisStatus = "Loaded saved Stockfish review (${saved.size} plies)"
                saved
            } else {
                analysisStatus = "Not analyzed yet — tap Start review"
                api.buildPlaceholderAnalyses(game)
            }
            applyAnalyses(game, finalList)
            currentTab = BottomTab.REVIEW
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { try { db.cleanupDatabase() } catch (_: Exception) {} }
        val profile = db.getUserProfile()
        if (profile.username.isNotBlank()) username = profile.username
        if (!profile.isFirstLaunch) platform = profile.platform
        val saved = filterGamesForAccount(db.getAllGames(200), username, platform)
        if (saved.isNotEmpty()) {
            games = saved
            selectedGame = saved.first()
        }
        refreshSummaries()
    }

    LaunchedEffect(analysisState.completedVersion) {
        val v = analysisState.completedVersion
        if (v > 0) {
            refreshSummaries()
            if (analysisState.lastGameId == selectedGame.id) {
                applyAnalyses(selectedGame, analysisState.lastResults)
                analysisStatus = analysisState.status
            } else if (analysisState.lastGameId == 0L) {
                // A batch finished: load the open game's new review, if it has one.
                val saved = db.getMoveAnalyses(selectedGame.id)
                if (saved.isNotEmpty()) applyAnalyses(selectedGame, saved)
                analysisStatus = analysisState.status
            }
        }
    }

    fun fetchAndSave() {
        if (username.isBlank()) { statusMessage = "Enter a username first"; return }
        if (platform == Platform.MANUAL) { statusMessage = "Pick Chess.com or Lichess to fetch games"; return }

        scope.launch {
            isLoading = true
            statusMessage = "Fetching ${platform.label} games…"
            db.saveUserProfile(UserProfile(username = username.trim(), platform = platform, isFirstLaunch = false))
            val result = api.fetchGames(platform, username.trim(), limit = 30)
            result.onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    db.insertGames(fetched)
                    val fresh = filterGamesForAccount(db.getAllGames(200), username, platform)
                    games = fresh
                    if (fresh.isNotEmpty()) {
                        selectedGame = fresh.first()
                    }
                    statusMessage = "Loaded ${fresh.size} games for ${username.trim()}"
                    refreshSummaries()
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
        val gameToAnalyze = selectedGame
        AnalysisManager.initialize(context.applicationContext, db)
        AnalysisManager.startAnalysis(context.applicationContext, gameToAnalyze, depth)
    }

    Scaffold(
        containerColor = ChessLensTheme.Background,
        bottomBar = {
            NavigationBar(containerColor = ChessLensTheme.Surface, tonalElevation = 0.dp) {
                BottomTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon, contentDescription = tab.label,
                                tint = if (currentTab == tab) ChessLensTheme.Gold else ChessLensTheme.TextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                color = if (currentTab == tab) ChessLensTheme.Gold else ChessLensTheme.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().background(ChessLensTheme.Background).padding(innerPadding)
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
                            val ids = withContext(Dispatchers.IO) { db.insertGames(listOf(parsedGame)) }
                            val saved = if (ids.isNotEmpty()) {
                                withContext(Dispatchers.IO) { db.getGameById(ids.first()) }
                                    ?: parsedGame.copy(id = ids.first())
                            } else parsedGame
                            val fresh = db.getAllGames(50)
                            games = if (fresh.isNotEmpty()) fresh else listOf(saved)
                            openGameForReview(saved)
                        }
                    },
                    onOpenSampleReview = { openGameForReview(MockData.sampleGame.copy(id = 0)) },
                    onFetchGames = { fetchAndSave() },
                    onOpenInsights = { currentTab = BottomTab.INSIGHTS },
                    isLoading = isLoading,
                    statusMessage = statusMessage
                )

                BottomTab.GAMES -> GamesListScreen(
                    games = games.ifEmpty { MockData.sampleGames },
                    summaries = summaries,
                    playerName = username.ifBlank { "MohChess" },
                    onSelectGame = { game -> openGameForReview(game) },
                    pinnedGames = pinnedGames,
                    pinnedIds = pinnedIds,
                    onTogglePin = { game -> pinnedIds = PinnedGamesStore.togglePin(context, game.id) },
                    onRefresh = { fetchAndSave() }
                )

                BottomTab.REVIEW -> ReviewScreen(
                    game = selectedGame,
                    analyses = analyses,
                    whiteReport = whiteReport,
                    blackReport = blackReport,
                    isAnalyzing = isAnalyzing,
                    analyzingPly = if (analysisState.gameId == selectedGame.id) analysisState.currentPly else 0,
                    analysisStatus = analysisStatus,
                    analysisProgress = analysisProgress,
                    onRunStockfish = { depth -> runStockfishAnalysis(depth) },
                    onCancelStockfish = { AnalysisManager.cancel() }
                )

                BottomTab.INSIGHTS -> InsightsScreen(
                    summary = insightsSummary,
                    onRefresh = { refreshInsights() },
                    onOpenGames = { currentTab = BottomTab.GAMES },
                    isAnalyzing = isAnalyzing,
                    analysisStatus = analysisStatus,
                    analysisProgress = analysisProgress,
                    onReviewAll = {
                        AnalysisManager.startBatchAnalysis(
                            context = context, games = games, depth = 13,
                            onGameFinished = {
                                refreshSummaries()
                                refreshInsights()
                            }
                        )
                    },
                    onCancelBatch = { AnalysisManager.cancel() }
                )
            }
        }
    }
}