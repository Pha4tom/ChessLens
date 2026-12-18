package com.moh.chesslens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.move.MoveList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

// ─────────────────────────────────────────────────────────────
//  ENGINE DATA MODELS
// ─────────────────────────────────────────────────────────────

data class EngineLine(
    val multipv: Int,
    val depth: Int,
    val scoreCp: Int?,
    val mateIn: Int?,
    val pv: List<String>
) {
    val bestMoveUci: String get() = pv.firstOrNull() ?: ""
    val effectiveCp: Int
        get() = scoreCp ?: when {
            mateIn == null -> 0
            mateIn > 0 -> 10_000 - mateIn * 100
            else -> -10_000 - mateIn * 100
        }
}

data class PositionEval(
    val fen: String,
    val bestMoveUci: String,
    val lines: List<EngineLine>
) {
    val bestLine: EngineLine? get() = lines.firstOrNull()
    val topScoreCp: Int get() = bestLine?.effectiveCp ?: 0
    val topMateIn: Int? get() = bestLine?.mateIn
    val alternatives: List<String>
        get() = lines.drop(1).mapNotNull { it.bestMoveUci.takeIf { m -> m.isNotBlank() } }
}

data class EngineAnalysisProgress(
    val currentPly: Int,
    val totalPlies: Int,
    val latestMoveSan: String
)

// ─────────────────────────────────────────────────────────────
//  STOCKFISH ENGINE (Headless WebView + Localhost Bridge)
// ─────────────────────────────────────────────────────────────

class StockfishEngine(
    private val context: Context,
    private val db: DatabaseHelper? = null
) {
    companion object {
        private const val STOCKFISH_DIR = "stockfish"
        private const val STOCKFISH_FILE = "stockfish.js"
        private const val DEFAULT_DEPTH = 12
        private const val DEFAULT_MULTIPV = 3
        private const val DEFAULT_TIMEOUT_MS = 20_000L

        private val CDN_URLS = listOf(
            "https://cdnjs.cloudflare.com/ajax/libs/stockfish.js/10.0.2/stockfish.js",
            "https://cdn.jsdelivr.net/npm/stockfish.js@10.0.2/stockfish.js",
            "https://unpkg.com/stockfish.js@10.0.2/stockfish.js"
        )
    }

    private val memCache = FenEvalCache(512)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initialized = AtomicBoolean(false)
    private val searching = AtomicBoolean(false)

    private var webView: WebView? = null
    private var serverSocket: ServerSocket? = null
    private var serverThread: Thread? = null
    private var serverPort: Int = 0

    private var uciReadyDeferred: CompletableDeferred<Boolean>? = null
    private var readyOkDeferred: CompletableDeferred<Boolean>? = null
    private var activeSearchDeferred: CompletableDeferred<PositionEval>? = null

    private val currentLines = mutableMapOf<Int, EngineLine>()
    private var currentFen: String = ""
    private var currentDepth = DEFAULT_DEPTH
    private var currentMultiPv = DEFAULT_MULTIPV
    private var lastMultiPvSent = -1

    // ─────────────────────────────────────────────────────────
    //  INITIALIZATION
    // ─────────────────────────────────────────────────────────

    suspend fun ensureInitialized(onStatus: (String) -> Unit = {}): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (initialized.get()) return@withContext Result.success(Unit)
            try {
                onStatus("Preparing local Stockfish engine…")
                val engineFile = ensureEngineFile(onStatus)

                onStatus("Starting local engine bridge…")
                startLocalServer(engineFile)

                onStatus("Booting WebView engine…")
                val bootOk = bootWebView()
                if (!bootOk) {
                    return@withContext Result.failure(IllegalStateException("Engine failed to boot"))
                }

                initialized.set(true)
                onStatus("Stockfish ready")
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun ensureEngineFile(onStatus: (String) -> Unit): File {
        val dir = File(context.filesDir, STOCKFISH_DIR).apply { mkdirs() }
        val dest = File(dir, STOCKFISH_FILE)
        if (dest.exists() && dest.length() > 50_000L) {
            return dest
        }

        try {
            context.assets.open("$STOCKFISH_DIR/$STOCKFISH_FILE").use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
                if (dest.length() > 50_000L) return dest
            }
        } catch (_: Exception) {
            // Not bundled in assets; download once below
        }

        var lastError: Exception? = null
        for ((idx, urlStr) in CDN_URLS.withIndex()) {
            try {
                onStatus("Downloading Stockfish once (${idx + 1}/${CDN_URLS.size})…")
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "ChessLens/1.0")
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("HTTP ${conn.responseCode}")
                    }
                    conn.inputStream.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (dest.length() > 50_000L) return dest
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "Could not obtain Stockfish engine (${lastError?.message ?: "network error"}). " +
                    "Connect once or place stockfish.js in app/src/main/assets/stockfish/."
        )
    }

    private fun startLocalServer(engineFile: File) {
        val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        serverPort = socket.localPort

        val thread = Thread {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    handleHttpClient(client, engineFile)
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }.apply {
            isDaemon = true
            name = "ChessLens-StockfishHttp"
            start()
        }
        serverThread = thread
    }

    private fun handleHttpClient(client: Socket, engineFile: File) {
        try {
            client.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val requestLine = reader.readLine() ?: return
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val path = requestLine.split(" ").getOrNull(1) ?: "/"
                val out = sock.getOutputStream()

                when {
                    path.startsWith("/stockfish.js") -> {
                        val bytes = engineFile.readBytes()
                        writeHttpResponse(
                            out,
                            "200 OK",
                            "application/javascript; charset=utf-8",
                            bytes
                        )
                    }
                    else -> {
                        val html = buildBridgeHtml().toByteArray(Charsets.UTF_8)
                        writeHttpResponse(
                            out,
                            "200 OK",
                            "text/html; charset=utf-8",
                            html
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun writeHttpResponse(
        out: OutputStream,
        status: String,
        contentType: String,
        body: ByteArray
    ) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Cross-Origin-Opener-Policy: same-origin\r\n")
            append("Cross-Origin-Embedder-Policy: require-corp\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun buildBridgeHtml(): String = """
        <!DOCTYPE html>
        <html>
        <head><meta charset="utf-8"><title>Stockfish Bridge</title></head>
        <body>
        <script>
        (function() {
            var engine = null;
            var useFallbackScript = false;

            function emit(line) {
                if (line && window.AndroidBridge) {
                    window.AndroidBridge.onUciLine(String(line));
                }
            }

            function startWorker() {
                try {
                    engine = new Worker('/stockfish.js');
                    engine.onmessage = function(e) {
                        var msg = (typeof e === 'string') ? e : (e && e.data ? e.data : '');
                        emit(msg);
                    };
                    engine.onerror = function(err) {
                        emit('info string worker_error ' + (err && err.message ? err.message : 'unknown'));
                    };
                    emit('info string bridge_worker_started');
                    window.AndroidBridge.onEngineReady();
                } catch (e) {
                    loadFallbackScript();
                }
            }

            function loadFallbackScript() {
                if (useFallbackScript) return;
                useFallbackScript = true;
                var s = document.createElement('script');
                s.src = '/stockfish.js';
                s.onload = function() {
                    try {
                        var sf = (typeof STOCKFISH === 'function') ? STOCKFISH() : (window.STOCKFISH ? STOCKFISH() : null);
                        if (!sf) {
                            emit('info string fallback_failed');
                            return;
                        }
                        sf.onmessage = function(line) { emit(line); };
                        engine = {
                            postMessage: function(cmd) {
                                if (sf.postMessage) sf.postMessage(cmd);
                            }
                        };
                        emit('info string bridge_fallback_started');
                        window.AndroidBridge.onEngineReady();
                    } catch (err) {
                        emit('info string fallback_error ' + err);
                    }
                };
                s.onerror = function() {
                    emit('info string script_load_error');
                };
                document.body.appendChild(s);
            }

            window.sendUci = function(cmd) {
                if (engine && engine.postMessage) {
                    try {
                        engine.postMessage(cmd);
                    } catch (e) {
                        if (!useFallbackScript) loadFallbackScript();
                    }
                }
            };

            startWorker();
        })();
        </script>
        </body>
        </html>
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun bootWebView(): Boolean = withContext(Dispatchers.Main) {
        val readyDeferred = CompletableDeferred<Boolean>()
        val uciDeferred = CompletableDeferred<Boolean>()
        val isReadyDeferred = CompletableDeferred<Boolean>()
        uciReadyDeferred = uciDeferred
        readyOkDeferred = isReadyDeferred

        val wv = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.builtInZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(
                        "(function(){ if (window.sendUci) { window.sendUci('uci'); return 'sent'; } return 'wait'; })();",
                        null
                    )
                }
            }
            addJavascriptInterface(UciBridge { line ->
                handleUciLine(line, uciDeferred, isReadyDeferred, readyDeferred)
            }, "AndroidBridge")
        }
        webView = wv
        wv.loadUrl("http://127.0.0.1:$serverPort/index.html")

        try {
            val booted = withTimeout(15_000L) { readyDeferred.await() }
            if (!booted) return@withContext false

            sendRawUci("uci")
            withTimeout(10_000L) { uciDeferred.await() }

            sendRawUci("setoption name MultiPV value $DEFAULT_MULTIPV")
            lastMultiPvSent = DEFAULT_MULTIPV
            sendRawUci("isready")
            withTimeout(10_000L) { isReadyDeferred.await() }

            sendRawUci("ucinewgame")
            sendRawUci("isready")
            true
        } catch (_: TimeoutCancellationException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    // ─────────────────────────────────────────────────────────
    //  JS BRIDGE + UCI PARSER
    // ─────────────────────────────────────────────────────────

    private inner class UciBridge(private val onLine: (String) -> Unit) {
        @JavascriptInterface
        fun onEngineReady() {
            mainHandler.post { uciReadyDeferred?.complete(true) }
        }

        @JavascriptInterface
        fun onUciLine(line: String) {
            onLine(line)
        }
    }

    private fun handleUciLine(
        rawLine: String,
        uciDeferred: CompletableDeferred<Boolean>,
        readyDeferred: CompletableDeferred<Boolean>,
        bootDeferred: CompletableDeferred<Boolean>
    ) {
        val line = rawLine.trim()
        if (line.isEmpty()) return

        mainHandler.post {
            when {
                line == "uciok" -> {
                    bootDeferred.complete(true)
                    uciDeferred.complete(true)
                }
                line == "readyok" -> {
                    readyDeferred.complete(true)
                }
                line.startsWith("bestmove") -> {
                    val parts = line.split(Regex("\\s+"))
                    val best = parts.getOrNull(1)?.takeIf { it != "(none)" } ?: ""
                    val linesSorted = currentLines.values.sortedBy { it.multipv }
                    val eval = PositionEval(
                        fen = currentFen,
                        bestMoveUci = best,
                        lines = if (linesSorted.isNotEmpty()) linesSorted else listOf(
                            EngineLine(
                                multipv = 1,
                                depth = currentDepth,
                                scoreCp = 0,
                                mateIn = null,
                                pv = if (best.isNotBlank()) listOf(best) else emptyList()
                            )
                        )
                    )
                    val deferred = activeSearchDeferred
                    activeSearchDeferred = null
                    searching.set(false)
                    deferred?.complete(eval)
                }
                line.startsWith("info ") && line.contains(" pv ") -> {
                    parseInfoLine(line)
                }
            }
        }
    }

    private fun parseInfoLine(line: String) {
        val tokens = line.split(Regex("\\s+"))
        var depth = 0
        var multipv = 1
        var scoreCp: Int? = null
        var mateIn: Int? = null
        val pv = mutableListOf<String>()

        var i = 1
        while (i < tokens.size) {
            when (tokens[i]) {
                "depth" -> {
                    depth = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 0
                    i += 2
                }
                "multipv" -> {
                    multipv = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 1
                    i += 2
                }
                "score" -> {
                    when (tokens.getOrNull(i + 1)) {
                        "cp" -> {
                            scoreCp = tokens.getOrNull(i + 2)?.toIntOrNull()
                            i += 3
                        }
                        "mate" -> {
                            mateIn = tokens.getOrNull(i + 2)?.toIntOrNull()
                            i += 3
                        }
                        else -> i += 2
                    }
                }
                "pv" -> {
                    i += 1
                    while (i < tokens.size) {
                        pv.add(tokens[i])
                        i++
                    }
                }
                else -> i += 1
            }
        }

        if (depth > 0 && pv.isNotEmpty()) {
            currentLines[multipv] = EngineLine(
                multipv = multipv,
                depth = depth,
                scoreCp = scoreCp,
                mateIn = mateIn,
                pv = pv
            )
        }
    }

    // ─────────────────────────────────────────────────────────
    //  PUBLIC ANALYSIS API
    // ─────────────────────────────────────────────────────────

    suspend fun analyzePosition(
        fen: String,
        depth: Int = DEFAULT_DEPTH,
        multiPv: Int = DEFAULT_MULTIPV,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): PositionEval = withContext(Dispatchers.IO) {
        memCache.get(fen, depth, multiPv)?.let { cached ->
            return@withContext PositionEval(
                fen = fen,
                bestMoveUci = cached.bestMoveUci,
                lines = listOf(
                    EngineLine(
                        multipv = 1,
                        depth = depth,
                        scoreCp = cached.evalCp,
                        mateIn = cached.mateIn,
                        pv = listOf(cached.bestMoveUci)
                    )
                )
            )
        }

        val cacheKey = memCache.key(fen, depth, multiPv)
        db?.getCachedEval(cacheKey)?.let { cached ->
            memCache.put(fen, depth, multiPv, cached)
            return@withContext PositionEval(
                fen = fen,
                bestMoveUci = cached.bestMoveUci,
                lines = listOf(
                    EngineLine(
                        multipv = 1,
                        depth = depth,
                        scoreCp = cached.evalCp,
                        mateIn = cached.mateIn,
                        pv = listOf(cached.bestMoveUci)
                    )
                )
            )
        }

        ensureInitialized().getOrThrow()

        val result = runUciSearch(fen, depth, multiPv, timeoutMs)

        result.bestLine?.let { best ->
            val entry = FenEvalCache.Entry(
                bestMoveUci = best.bestMoveUci,
                evalCp = best.effectiveCp,
                mateIn = best.mateIn
            )
            memCache.put(fen, depth, multiPv, entry)
            db?.putCachedEval(cacheKey, entry)
        }
        result
    }

    private suspend fun runUciSearch(
        fen: String,
        depth: Int,
        multiPv: Int,
        timeoutMs: Long
    ): PositionEval {
        while (searching.get()) {
            delay(25)
        }
        searching.set(true)

        val deferred = CompletableDeferred<PositionEval>()
        withContext(Dispatchers.Main) {
            currentFen = fen
            currentDepth = depth
            currentMultiPv = multiPv
            currentLines.clear()
            activeSearchDeferred = deferred

            if (lastMultiPvSent != multiPv) {
                sendRawUci("setoption name MultiPV value $multiPv")
                lastMultiPvSent = multiPv
            }
            sendRawUci("position fen $fen")
            sendRawUci("go depth $depth")
        }

        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (_: TimeoutCancellationException) {
            withContext(Dispatchers.Main) {
                sendRawUci("stop")
            }
            try {
                withTimeout(1_500L) { deferred.await() }
            } catch (_: Exception) {
                val linesSorted = currentLines.values.sortedBy { it.multipv }
                val fallbackBest = linesSorted.firstOrNull()?.bestMoveUci ?: ""
                activeSearchDeferred = null
                searching.set(false)
                PositionEval(
                    fen = fen,
                    bestMoveUci = fallbackBest,
                    lines = linesSorted
                )
            }
        }
    }

    /**
     * Analyzes every move in [game] using Stockfish with two-phase optimization.
     * Uses MoveList().loadFromSan() to convert SAN moves directly into legal Move objects.
     */
    suspend fun analyzeGame(
        game: ChessGame,
        depth: Int = DEFAULT_DEPTH,
        onProgress: (EngineAnalysisProgress) -> Unit = {}
    ): List<MoveAnalysis> = withContext(Dispatchers.IO) {
        val sanMoves = game.moves.ifEmpty {
            try {
                PgnParser.extractMoves(game.pgn)
            } catch (_: Exception) {
                emptyList()
            }
        }
        if (sanMoves.isEmpty()) return@withContext emptyList()

        val board = Board()
        val rawSteps = mutableListOf<RawStep>()

        val moveList = try {
            MoveList().apply { loadFromSan(sanMoves.joinToString(" ")) }
        } catch (_: Exception) {
            null
        }

        if (moveList != null && moveList.size == sanMoves.size) {
            moveList.forEachIndexed { idx, move ->
                val ply = idx + 1
                val fenBefore = board.fen
                val uci = move.from.toString().lowercase(Locale.US) +
                        move.to.toString().lowercase(Locale.US)

                try {
                    board.doMove(move)
                } catch (_: Exception) {
                    return@forEachIndexed
                }
                val fenAfter = board.fen
                val san = sanMoves.getOrElse(idx) { uci }
                rawSteps.add(RawStep(ply, (ply + 1) / 2, san, uci, fenBefore, fenAfter))
            }
        }

        if (rawSteps.isEmpty()) return@withContext emptyList()

        ensureInitialized().getOrThrow()

        val analyses = mutableListOf<MoveAnalysis>()
        val evalAfterCache = mutableMapOf<String, Int>()

        for (step in rawSteps) {
            onProgress(
                EngineAnalysisProgress(
                    currentPly = step.ply,
                    totalPlies = rawSteps.size,
                    latestMoveSan = step.san
                )
            )

            val evalBefore = analyzePosition(step.fenBefore, depth = depth, multiPv = DEFAULT_MULTIPV)
            val bestLine = evalBefore.bestLine
            val bestUci = evalBefore.bestMoveUci
            val isBestMove = bestUci.equals(step.uci, ignoreCase = true)

            val evalBeforeMover = evalBefore.topScoreCp
            val mateBefore = evalBefore.topMateIn

            val evalAfterMover: Int
            val mateAfter: Int?

            if (isBestMove) {
                evalAfterMover = evalBeforeMover
                mateAfter = mateBefore
            } else {
                val cachedOpponentCp = evalAfterCache[step.fenAfter]
                if (cachedOpponentCp != null) {
                    evalAfterMover = -cachedOpponentCp
                    mateAfter = null
                } else {
                    val postEval = analyzePosition(
                        step.fenAfter,
                        depth = depth,
                        multiPv = 1
                    )
                    evalAfterCache[step.fenAfter] = postEval.topScoreCp
                    evalAfterMover = -postEval.topScoreCp
                    mateAfter = postEval.topMateIn?.let { -it }
                }
            }

            evalAfterCache[step.fenBefore] = evalBeforeMover

            val classification = when {
                isBestMove && isSacrificeOrOnlyMove(step.fenBefore, step.fenAfter) ->
                    MoveClassification.GREAT
                else -> MoveClassifier.classify(
                    evalBeforeCp = evalBeforeMover,
                    evalAfterCp = evalAfterMover,
                    isBestMove = isBestMove,
                    isBookMove = step.ply <= 6 && abs(evalBeforeMover) < 60
                )
            }

            val cpLoss = max(0, evalBeforeMover - evalAfterMover)
            val winProbLoss = WinProbability.loss(evalBeforeMover, evalAfterMover)
            val accuracy = if (isBestMove) 100.0 else {
                AccuracyCalculator.perMove(evalBeforeMover, evalAfterMover)
            }

            analyses.add(
                MoveAnalysis(
                    ply = step.ply,
                    moveNumber = step.moveNumber,
                    san = step.san,
                    uci = step.uci,
                    fenBefore = step.fenBefore,
                    fenAfter = step.fenAfter,
                    evalBeforeCp = evalBeforeMover,
                    evalAfterCp = evalAfterMover,
                    mateInBefore = mateBefore,
                    mateInAfter = mateAfter,
                    bestMoveUci = bestUci.takeIf { it.isNotBlank() },
                    bestEvalCp = bestLine?.effectiveCp,
                    bestMateIn = bestLine?.mateIn,
                    alternativeMoves = evalBefore.alternatives,
                    classification = classification,
                    cpLoss = cpLoss,
                    winProbLoss = winProbLoss,
                    accuracy = accuracy,
                    isBestMove = isBestMove
                )
            )
        }

        analyses
    }

    private fun isSacrificeOrOnlyMove(fenBefore: String, fenAfter: String): Boolean {
        val before = FenUtils.materialBalance(fenBefore)
        val after = FenUtils.materialBalance(fenAfter)
        val mover = FenUtils.sideToMove(fenBefore)
        val deltaForMover = if (mover == Side.WHITE) (after - before) else (before - after)
        return deltaForMover <= -2
    }

    private data class RawStep(
        val ply: Int,
        val moveNumber: Int,
        val san: String,
        val uci: String,
        val fenBefore: String,
        val fenAfter: String
    )

    // ─────────────────────────────────────────────────────────
    //  LOW-LEVEL UCI SEND / RELEASE
    // ─────────────────────────────────────────────────────────

    private suspend fun sendRawUci(command: String) {
        withContext(Dispatchers.Main) {
            val wv = webView ?: return@withContext
            val escaped = command
                .replace("\\", "\\\\")
                .replace("'", "\\'")
            wv.evaluateJavascript(
                "(function(){ if (window.sendUci) window.sendUci('$escaped'); })();",
                null
            )
        }
    }

    fun release() {
        try {
            mainHandler.post {
                webView?.evaluateJavascript(
                    "(function(){ if (window.sendUci) window.sendUci('quit'); })();",
                    null
                )
                webView?.destroy()
                webView = null
            }
            serverSocket?.close()
            serverSocket = null
        } catch (_: Exception) {
        }
    }
}