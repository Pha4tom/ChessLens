package com.moh.chesslens

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object AnalysisManager {
    data class State(
        val isAnalyzing: Boolean = false,
        val gameId: Long = 0,
        val status: String? = null,
        val progress: Float = 0f,
        val completedVersion: Int = 0,
        val lastGameId: Long = 0,
        val lastResults: List<MoveAnalysis> = emptyList()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var engine: StockfishEngine? = null
    private var db: DatabaseHelper? = null
    private var appContext: Context? = null
    private var analysisJob: Job? = null
    private var runId: Long = 0L
    @Volatile private var lastNotif = 0L

    fun initialize(context: Context, database: DatabaseHelper) {
        val app = context.applicationContext
        appContext = app
        db = database
        if (engine == null) engine = StockfishEngine(app, database)
    }

    fun startAnalysis(context: Context, game: ChessGame, depth: Int) {
        val app = context.applicationContext
        if (db == null) initialize(app, DatabaseHelper(app))
        analysisJob?.cancel()
        engine?.cancelAnalysis()

        val id = ++runId
        val startStatus = if (depth <= 13) "Fast pass: depth 12, 220ms/position (MultiPV 3)…"
        else "Fast pass (d12) + deep pass (d$depth) on critical positions…"
        _state.value = _state.value.copy(
            isAnalyzing = true, gameId = game.id, status = startStatus, progress = 0f
        )

        try {
            app.startForegroundService(Intent(app, AnalysisService::class.java))
        } catch (_: Exception) {}

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val results = engine!!.analyzeGame(
                    game = game,
                    depth = depth,
                    playerRating = game.whiteRating ?: game.blackRating
                ) { prog ->
                    if (id != runId) return@analyzeGame
                    val frac = if (prog.totalPlies > 0) prog.currentPly.toFloat() / prog.totalPlies.toFloat() else 0f
                    _state.value = _state.value.copy(
                        progress = frac,
                        status = "Move ${prog.currentPly}/${prog.totalPlies} • ${prog.latestMoveSan}"
                    )
                    updateNotifThrottled(app, frac, "Move ${prog.currentPly}/${prog.totalPlies}")
                }
                if (id != runId) return@launch
                if (results.isNotEmpty()) {
                    val database = db
                    if (game.id > 0 && database != null) {
                        try {
                            database.saveMoveAnalyses(game.id, results)
                            database.markGameAnalyzed(game.id)
                        } catch (_: Exception) {}
                    }
                    _state.value = _state.value.copy(
                        isAnalyzing = false,
                        progress = 1f,
                        status = "Done — analyzed ${results.size} plies (depth $depth)",
                        completedVersion = _state.value.completedVersion + 1,
                        lastGameId = game.id,
                        lastResults = results
                    )
                } else {
                    _state.value = _state.value.copy(isAnalyzing = false, status = "No moves to analyze")
                }
            } catch (_: CancellationException) {
                if (id == runId) {
                    _state.value = _state.value.copy(isAnalyzing = false, status = "Analysis cancelled")
                }
            } catch (e: Exception) {
                if (id == runId) {
                    _state.value = _state.value.copy(
                        isAnalyzing = false, status = "Engine error: ${e.message ?: "unknown"}"
                    )
                }
            } finally {
                if (id == runId) stopService(app)
            }
        }
        analysisJob = job
        job.start()
    }

    fun cancel() {
        runId++
        analysisJob?.cancel()
        engine?.cancelAnalysis()
        appContext?.let { stopService(it) }
        _state.value = _state.value.copy(isAnalyzing = false, status = "Analysis cancelled")
    }

    private fun stopService(context: Context) {
        try { context.stopService(Intent(context, AnalysisService::class.java)) } catch (_: Exception) {}
    }

    private fun updateNotifThrottled(context: Context, progress: Float, text: String) {
        val now = System.currentTimeMillis()
        if (now - lastNotif < 1000L) return
        lastNotif = now
        AnalysisService.updateNotification(context, progress, text)
    }
}