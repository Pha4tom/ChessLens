package com.moh.chesslens

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object AnalysisManager {
    data class State(
        val isAnalyzing: Boolean = false,
        val gameId: Long = 0,
        val currentPly: Int = 0,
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
            isAnalyzing = true, gameId = game.id, currentPly = 0, status = startStatus, progress = 0f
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
val currentMove = (prog.currentPly + 1) / 2
val totalMoves = (prog.totalPlies + 1) / 2
_state.value = _state.value.copy(
    progress = frac,
    currentPly = prog.currentPly,
    status = "Move $currentMove/$totalMoves • ${prog.latestMoveSan}"
)
updateNotifThrottled(app, frac, "Move $currentMove/$totalMoves")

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

    private const val MAX_PARALLEL_WORKERS = 2
    private const val DEFAULT_BATCH_DEPTH = 13

    fun startBatchAnalysis(
        context: Context,
        games: List<ChessGame>,
        depth: Int = DEFAULT_BATCH_DEPTH,
        onGameFinished: () -> Unit = {}
    ) {
        val app = context.applicationContext
        val database = db ?: DatabaseHelper(app).also { initialize(app, it) }

        analysisJob?.cancel()
        engine?.cancelAnalysis()
        val id = ++runId

        // gameId = 0 marks a batch run.
        _state.value = _state.value.copy(
            isAnalyzing = true, gameId = 0, currentPly = 0, progress = 0f,
            status = "Batch review starting…"
        )

        try {
            app.startForegroundService(Intent(app, AnalysisService::class.java))
        } catch (_: Exception) {}

        val job = scope.launch(start = CoroutineStart.LAZY) {
            var workers = emptyList<StockfishEngine>()
            try {
                val pending = games.filter { g ->
                    g.id > 0 && database.getGameById(g.id) != null &&
                        database.getMoveAnalyses(g.id).none { it.isAnalyzed }
                }
                if (pending.isEmpty()) {
                    if (id == runId) {
                        _state.value = _state.value.copy(isAnalyzing = false, status = "All games are already analyzed")
                    }
                    return@launch
                }

                val primary = engine ?: StockfishEngine(app, database).also { engine = it }
                workers = listOf(primary)
                // Boot one at a time so both don't write the engine files at once.
                primary.ensureInitialized()
                if (pending.size > 1 && MAX_PARALLEL_WORKERS > 1) {
                    val extras = List(MAX_PARALLEL_WORKERS - 1) { StockfishEngine(app, database) }
                    workers = workers + extras
                    extras.forEach { if (it.ensureInitialized().isFailure) workers = workers - it }
                }

                val running = workers
                val nextIndex = AtomicInteger(0)
                val lock = Any()
                val workerProgress = FloatArray(running.size)
                var done = 0
                var failed = 0

                // Call only while holding the lock.
                fun publish() {
                    if (id != runId) return
                    val frac = ((done + failed + workerProgress.sum()) / pending.size).coerceIn(0f, 1f)
                    val text = "Done $done/${pending.size} • ${running.size}x running (d$depth)"
                    _state.value = _state.value.copy(progress = frac, status = text)
                    updateNotifThrottled(app, frac, text)
                }

                coroutineScope {
                    running.mapIndexed { workerIdx, worker ->
                        async(Dispatchers.IO) {
                            while (id == runId) {
                                val game = pending.getOrNull(nextIndex.getAndIncrement()) ?: break
                                val saved = try {
                                    val results = worker.analyzeGame(
                                        game = game,
                                        depth = depth,
                                        playerRating = game.whiteRating ?: game.blackRating
                                    ) { prog ->
                                        if (id != runId) return@analyzeGame
                                        synchronized(lock) {
                                            workerProgress[workerIdx] =
                                                if (prog.totalPlies > 0) prog.currentPly.toFloat() / prog.totalPlies else 0f
                                            publish()
                                        }
                                    }
                                    if (id == runId && results.isNotEmpty()) {
                                        database.saveMoveAnalyses(game.id, results)
                                        database.markGameAnalyzed(game.id)
                                        true
                                    } else false
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    false // one bad game shouldn't end the batch
                                }
                                if (id != runId) break
                                synchronized(lock) {
                                    workerProgress[workerIdx] = 0f
                                    if (saved) done++ else failed++
                                    publish()
                                }
                                if (saved) onGameFinished()
                            }
                        }
                    }.awaitAll()
                }
                if (id == runId) {
                    val failNote = if (failed > 0) ", $failed failed" else ""
                    _state.value = _state.value.copy(
                        isAnalyzing = false,
                        progress = 1f,
                        status = "Done — analyzed $done/${pending.size} games (d$depth)$failNote",
                        completedVersion = _state.value.completedVersion + 1,
                        lastGameId = 0,
                        lastResults = emptyList()
                    )
                }
            } catch (_: CancellationException) {
                workers.forEach { it.cancelAnalysis() }
                if (id == runId) {
                    _state.value = _state.value.copy(isAnalyzing = false, status = "Batch cancelled")
                }
            } catch (e: Exception) {
                workers.forEach { it.cancelAnalysis() }
                if (id == runId) {
                    _state.value = _state.value.copy(isAnalyzing = false, status = "Engine error: ${e.message ?: "unknown"}")
                }
            } finally {
                // Keep the shared engine warm; free the extra WebViews.
                workers.drop(1).forEach { it.release() }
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