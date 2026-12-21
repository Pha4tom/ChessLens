package com.moh.chesslens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.MoveList
import kotlinx.coroutines.CancellationException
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
import kotlin.math.max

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

class StockfishEngine(
    private val context: Context,
    private val db: DatabaseHelper? = null
) {
    companion object {
        private const val STOCKFISH_DIR = "stockfish"
        private const val STOCKFISH_JS = "stockfish.js"
        private const val STOCKFISH_WASM = "stockfish.wasm"
        private const val ENGINE_VERSION = "sf19-lite-single"

        private const val FAST_DEPTH = 13
        private const val FAST_MULTIPV = 3
        private const val FAST_MOVETIME_MS = 220L

        private const val DEEP_MULTIPV = 3
        private const val DEEP_MOVETIME_MS = 800L
        private const val DEEP_CP_LOSS_THRESHOLD = 60

        private const val HARD_TIMEOUT_MS = 5_000L
        private const val MIN_JS_BYTES = 10_000L
        private const val MIN_WASM_BYTES = 500_000L

        private val JS_URLS = listOf(
            "https://unpkg.com/stockfish@19.0.1/bin/stockfish-19-lite-single.js",
            "https://cdn.jsdelivr.net/npm/stockfish@19.0.1/bin/stockfish-19-lite-single.js"
        )
        private val WASM_URLS = listOf(
            "https://unpkg.com/stockfish@19.0.1/bin/stockfish-19-lite-single.wasm",
            "https://cdn.jsdelivr.net/npm/stockfish@19.0.1/bin/stockfish-19-lite-single.wasm"
        )
        private const val FALLBACK_JS_URL =
            "https://unpkg.com/stockfish@19.0.1/bin/stockfish-19-asm.js"
    }

    private val memCache = FenEvalCache(512)
    private val fullEvalCache = android.util.LruCache<String, PositionEval>(256)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initialized = AtomicBoolean(false)
    private val searching = AtomicBoolean(false)

    private var webView: WebView? = null
    private var serverSocket: ServerSocket? = null
    private var serverPort: Int = 0

    private var uciDeferred: CompletableDeferred<Boolean>? = null
    private var readyOkDeferred: CompletableDeferred<Boolean>? = null
    private var activeSearchDeferred: CompletableDeferred<PositionEval>? = null

    private val currentLines = mutableMapOf<Int, EngineLine>()
    private var currentFen: String = ""
    private var currentDepth = FAST_DEPTH
    private var currentMultiPv = FAST_MULTIPV
    private var lastMultiPvSent = -1
    private var lastHashSent = -1

    @Volatile
    private var activeJobId: Long = 0L

    suspend fun ensureInitialized(onStatus: (String) -> Unit = {}): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (initialized.get()) return@withContext Result.success(Unit)
            try {
                onStatus("Preparing local Stockfish engine…")
                val (jsFile, wasmFile) = ensureEngineFiles(onStatus)

                onStatus("Starting local engine bridge…")
                startLocalServer(jsFile, wasmFile)

                onStatus("Booting WebView engine…")
                val bootResult = bootWebView()
                if (!bootResult.isSuccess) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            bootResult.exceptionOrNull()?.message ?: "Engine failed to boot"
                        )
                    )
                }

                initialized.set(true)
                onStatus("Stockfish ready")
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun ensureEngineFiles(onStatus: (String) -> Unit): Pair<File, File?> {
        val dir = File(context.filesDir, STOCKFISH_DIR).apply { mkdirs() }
        val jsDest = File(dir, STOCKFISH_JS)
        val wasmDest = File(dir, STOCKFISH_WASM)

        if (jsDest.exists() && jsDest.length() > MIN_JS_BYTES &&
            wasmDest.exists() && wasmDest.length() > MIN_WASM_BYTES
        ) {
            return jsDest to wasmDest
        }

        try {
            context.assets.open("$STOCKFISH_DIR/$STOCKFISH_JS").use { input ->
                jsDest.outputStream().use { output -> input.copyTo(output) }
            }
            try {
                context.assets.open("$STOCKFISH_DIR/$STOCKFISH_WASM").use { input ->
                    wasmDest.outputStream().use { output -> input.copyTo(output) }
                }
                if (jsDest.length() > MIN_JS_BYTES && wasmDest.length() > MIN_WASM_BYTES) {
                    return jsDest to wasmDest
                }
            } catch (_: Exception) {
                if (jsDest.length() > MIN_JS_BYTES) return jsDest to null
            }
        } catch (_: Exception) {
        }

        var lastError: Exception? = null
        for (i in JS_URLS.indices) {
            try {
                onStatus("Downloading Stockfish 19 lite (${i + 1}/${JS_URLS.size})…")
                downloadFile(JS_URLS[i], jsDest)
                downloadFile(WASM_URLS[i], wasmDest)
                if (jsDest.length() > MIN_JS_BYTES && wasmDest.length() > MIN_WASM_BYTES) {
                    return jsDest to wasmDest
                }
            } catch (e: Exception) {
                lastError = e
            }
        }

        try {
            onStatus("Downloading fallback asm.js Stockfish build…")
            downloadFile(FALLBACK_JS_URL, jsDest)
            if (jsDest.length() > MIN_JS_BYTES) return jsDest to null
        } catch (e: Exception) {
            lastError = e
        }

        throw IllegalStateException(
            "Could not obtain Stockfish (${lastError?.message ?: "network error"})."
        )
    }

    private fun downloadFile(urlStr: String, dest: File) {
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
        } finally {
            conn.disconnect()
        }
    }

    private fun startLocalServer(jsFile: File, wasmFile: File?) {
        val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        serverPort = socket.localPort

        Thread {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    handleHttpClient(client, jsFile, wasmFile)
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }.apply {
            isDaemon = true
            name = "ChessLens-StockfishHttp"
            start()
        }
    }

    private fun handleHttpClient(client: Socket, jsFile: File, wasmFile: File?) {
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
                        writeHttpResponse(
                            out, "200 OK", "text/javascript; charset=utf-8",
                            jsFile.readBytes()
                        )
                    }
                    path.endsWith(".wasm") && wasmFile != null -> {
                        writeHttpResponse(
                            out, "200 OK", "application/wasm",
                            wasmFile.readBytes()
                        )
                    }
                    else -> {
                        val html = buildBridgeHtml().toByteArray(Charsets.UTF_8)
                        writeHttpResponse(
                            out, "200 OK", "text/html; charset=utf-8", html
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
            function emit(line) {
                if (line && window.AndroidBridge) {
                    window.AndroidBridge.onUciLine(String(line));
                }
            }
            function fail(msg) {
                if (window.AndroidBridge) {
                    window.AndroidBridge.onEngineError(String(msg));
                }
            }
            try {
                engine = new Worker('/stockfish.js');
                engine.onmessage = function(e) {
                    var msg = (typeof e === 'string') ? e : (e && e.data ? e.data : '');
                    emit(msg);
                };
                engine.onerror = function(err) {
                    var msg = (err && err.message) ? err.message : 'worker_error';
                    fail(msg);
                };
                emit('info string bridge_worker_started');
                window.AndroidBridge.onEngineReady();
            } catch (e) {
                fail('bridge_error: ' + e);
            }
            window.sendUci = function(cmd) {
                if (engine && engine.postMessage) {
                    try { engine.postMessage(cmd); } catch (e) {
                        fail('post_message_error: ' + e);
                    }
                }
            };
        })();
        </script>
        </body>
        </html>
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun bootWebView(): Result<Boolean> = withContext(Dispatchers.Main) {
        val bootDeferred = CompletableDeferred<Boolean>()
        val uciOk = CompletableDeferred<Boolean>()
        val readyOk = CompletableDeferred<Boolean>()
        uciDeferred = uciOk
        readyOkDeferred = readyOk

        val wv = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(
                        "(function(){ if (window.sendUci) { window.sendUci('uci'); return 'sent'; } return 'wait'; })();",
                        null
                    )
                }
            }
            addJavascriptInterface(
                UciBridge(
                    onReady = {
                        mainHandler.post {
                            if (!bootDeferred.isCompleted) bootDeferred.complete(true)
                        }
                    },
                    onError = { msg ->
                        mainHandler.post {
                            if (!bootDeferred.isCompleted) {
                                bootDeferred.completeExceptionally(IllegalStateException(msg))
                            }
                        }
                    },
                    onUci = { line ->
                        handleUciLine(line, uciOk, readyOk)
                    }
                ),
                "AndroidBridge"
            )
        }
        webView = wv
        wv.loadUrl("http://127.0.0.1:$serverPort/index.html")

        try {
            withTimeout(20_000L) { bootDeferred.await() }
            sendRawUci("uci")
            withTimeout(10_000L) { uciOk.await() }

            sendRawUci("setoption name Hash value 16")
            lastHashSent = 16
            sendRawUci("setoption name Threads value 1")
            sendRawUci("setoption name MultiPV value $FAST_MULTIPV")
            lastMultiPvSent = FAST_MULTIPV

            sendRawUci("isready")
            withTimeout(10_000L) { readyOk.await() }

            sendRawUci("ucinewgame")
            sendRawUci("isready")
            Result.success(true)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Engine boot timed out"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private inner class UciBridge(
        private val onReady: () -> Unit,
        private val onError: (String) -> Unit,
        private val onUci: (String) -> Unit
    ) {
        @JavascriptInterface fun onEngineReady() = onReady()
        @JavascriptInterface fun onEngineError(msg: String) = onError(msg)
        @JavascriptInterface fun onUciLine(line: String) = onUci(line)
    }

    private fun handleUciLine(
        rawLine: String,
        uciOk: CompletableDeferred<Boolean>,
        readyOk: CompletableDeferred<Boolean>
    ) {
        val line = rawLine.trim()
        if (line.isEmpty()) return

        mainHandler.post {
            when {
                line == "uciok" -> uciOk.complete(true)
                line == "readyok" -> readyOk.complete(true)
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
                line.startsWith("info ") && line.contains(" pv ") -> parseInfoLine(line)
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

    fun cancelAnalysis() {
        activeJobId++
        mainHandler.post {
            if (searching.get()) {
                webView?.evaluateJavascript(
                    "(function(){ if (window.sendUci) window.sendUci('stop'); })();",
                    null
                )
            }
        }
    }

    suspend fun analyzePosition(
        fen: String,
        depth: Int = FAST_DEPTH,
        multiPv: Int = FAST_MULTIPV,
        movetimeMs: Long = FAST_MOVETIME_MS,
        modeTag: String = "fast",
        timeoutMs: Long = HARD_TIMEOUT_MS
    ): PositionEval = withContext(Dispatchers.IO) {
        val fullKey = "$ENGINE_VERSION|$modeTag|$fen|d$depth|p$multiPv"
        fullEvalCache.get(fullKey)?.let { return@withContext it }

        ensureInitialized().getOrThrow()
        val result = runUciSearch(fen, depth, multiPv, movetimeMs, timeoutMs)
        fullEvalCache.put(fullKey, result)

        result.bestLine?.let { best ->
            val entry = FenEvalCache.Entry(
                bestMoveUci = best.bestMoveUci,
                evalCp = best.effectiveCp,
                mateIn = best.mateIn
            )
            memCache.put(fen, depth, multiPv, entry)
            db?.putCachedEval(memCache.key(fen, depth, multiPv), entry)
        }
        result
    }

    private suspend fun runUciSearch(
        fen: String,
        depth: Int,
        multiPv: Int,
        movetimeMs: Long,
        timeoutMs: Long
    ): PositionEval {
        while (searching.get()) delay(20)
        searching.set(true)

        val deferred = CompletableDeferred<PositionEval>()
        withContext(Dispatchers.Main) {
            currentFen = fen
            currentDepth = depth
            currentMultiPv = multiPv
            currentLines.clear()
            activeSearchDeferred = deferred

            if (lastHashSent != 16) {
                sendRawUci("setoption name Hash value 16")
                lastHashSent = 16
            }
            if (lastMultiPvSent != multiPv) {
                sendRawUci("setoption name MultiPV value $multiPv")
                lastMultiPvSent = multiPv
            }
            sendRawUci("position fen $fen")
            sendRawUci("go depth $depth movetime $movetimeMs")
        }

        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (_: TimeoutCancellationException) {
            withContext(Dispatchers.Main) { sendRawUci("stop") }
            try {
                withTimeout(1_000L) { deferred.await() }
            } catch (_: Exception) {
                val linesSorted = currentLines.values.sortedBy { it.multipv }
                val fallbackBest = linesSorted.firstOrNull()?.bestMoveUci ?: ""
                activeSearchDeferred = null
                searching.set(false)
                PositionEval(fen = fen, bestMoveUci = fallbackBest, lines = linesSorted)
            }
        }
    }

    suspend fun analyzeGame(
        game: ChessGame,
        depth: Int = FAST_DEPTH,
        playerRating: Int? = null,
        onProgress: (EngineAnalysisProgress) -> Unit = {}
    ): List<MoveAnalysis> = withContext(Dispatchers.IO) {
        val jobId = ++activeJobId

        val sanMoves = game.moves.ifEmpty {
            try {
                PgnParser.extractMoves(game.pgn)
            } catch (_: Exception) {
                emptyList()
            }
        }
        if (sanMoves.isEmpty()) return@withContext emptyList()

        val board = Board()
        val startFen = board.fen
        val steps = mutableListOf<RawStep>()

        val moveList = try {
            MoveList().apply { loadFromSan(sanMoves.joinToString(" ")) }
        } catch (_: Exception) {
            null
        }

        if (moveList != null && moveList.size == sanMoves.size) {
            moveList.forEachIndexed { idx, move ->
                val ply = idx + 1
                val fenBefore = board.fen
                val legalCount = try {
                    board.legalMoves().size
                } catch (_: Exception) {
                    2
                }
                val uci = move.from.toString().lowercase(Locale.US) +
                        move.to.toString().lowercase(Locale.US)
                try {
                    board.doMove(move)
                } catch (_: Exception) {
                    return@forEachIndexed
                }
                val fenAfter = board.fen
                val san = sanMoves.getOrElse(idx) { uci }
                steps.add(
                    RawStep(
                        ply = ply,
                        moveNumber = (ply + 1) / 2,
                        san = san,
                        uci = uci,
                        fenBefore = fenBefore,
                        fenAfter = fenAfter,
                        fromSq = move.from,
                        toSq = move.to,
                        isForced = legalCount <= 1
                    )
                )
            }
        }

        if (steps.isEmpty()) return@withContext emptyList()
        if (jobId != activeJobId) throw CancellationException("Cancelled")

        ensureInitialized().getOrThrow()

        val fens = mutableListOf(startFen)
        steps.forEach { fens.add(it.fenAfter) }

        val evals = mutableListOf<PositionEval>()
        val fastDepth = minOf(depth, FAST_DEPTH)

        for ((idx, fen) in fens.withIndex()) {
            if (jobId != activeJobId) throw CancellationException("Cancelled")
            val displayPly = minOf(idx + 1, steps.size)
            val sanLabel = steps.getOrNull(max(0, idx - 1))?.san ?: "start"
            onProgress(
                EngineAnalysisProgress(
                    currentPly = displayPly,
                    totalPlies = steps.size,
                    latestMoveSan = sanLabel
                )
            )
            val eval = analyzePosition(
                fen = fen,
                depth = fastDepth,
                multiPv = FAST_MULTIPV,
                movetimeMs = FAST_MOVETIME_MS,
                modeTag = "fast"
            )
            evals.add(eval)
        }

        val analyses = mutableListOf<MoveAnalysis>()
        var inBook = true

        for (i in steps.indices) {
            val step = steps[i]
            val before = evals[i]
            val after = evals[i + 1]

            val isBestMove = before.bestMoveUci.equals(step.uci, ignoreCase = true)
            val evalBeforeMover = before.topScoreCp
            val mateBefore = before.topMateIn

            val evalAfterMover: Int
            val mateAfter: Int?
            if (isBestMove) {
                evalAfterMover = evalBeforeMover
                mateAfter = mateBefore
            } else {
                evalAfterMover = -after.topScoreCp
                mateAfter = after.topMateIn?.let { -it }
            }

            val isBookMove = if (inBook) {
                val book = OpeningBook.isBookMove(sanMoves.take(step.ply))
                if (!book) inBook = false
                book
            } else false

            val moverRating = if (step.ply % 2 == 1) {
                game.whiteRating ?: playerRating
            } else {
                game.blackRating ?: playerRating
            }

            val classification = classifyMove(
                step = step,
                before = before,
                after = after,
                isBestMove = isBestMove,
                evalBeforeMover = evalBeforeMover,
                evalAfterMover = evalAfterMover,
                mateBefore = mateBefore,
                mateAfter = mateAfter,
                isBookMove = isBookMove,
                isForcedMove = step.isForced,
                rating = moverRating
            )

            val cpLoss = computeCpLoss(evalBeforeMover, mateBefore, evalAfterMover, mateAfter)
            val winProbLoss = WinProbability.loss(
                evalBeforeMover, mateBefore, evalAfterMover, mateAfter, moverRating
            )
            val accuracy = when {
                step.isForced || isBookMove -> 100.0
                isBestMove -> 100.0
                else -> AccuracyCalculator.perMove(
                    evalBeforeMover, mateBefore, evalAfterMover, mateAfter, moverRating
                )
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
                    bestMoveUci = before.bestMoveUci.takeIf { it.isNotBlank() },
                    bestEvalCp = before.bestLine?.effectiveCp,
                    bestMateIn = before.bestLine?.mateIn,
                    alternativeMoves = before.alternatives,
                    classification = classification,
                    cpLoss = cpLoss,
                    winProbLoss = winProbLoss,
                    accuracy = accuracy,
                    isBestMove = isBestMove,
                    isBookMove = isBookMove,
                    isForcedMove = step.isForced
                )
            )
        }

        if (depth > FAST_DEPTH) {
            val criticalIndices = analyses.indices.filter { i ->
                analyses[i].classification in MoveClassification.suboptimal ||
                        analyses[i].cpLoss >= DEEP_CP_LOSS_THRESHOLD
            }
            if (criticalIndices.isNotEmpty()) {
                val deepEvals = mutableMapOf<Int, PositionEval>()

                suspend fun getDeepEval(fenIdx: Int): PositionEval {
                    deepEvals[fenIdx]?.let { return it }
                    if (jobId != activeJobId) throw CancellationException("Cancelled")
                    val eval = analyzePosition(
                        fen = fens[fenIdx],
                        depth = depth,
                        multiPv = DEEP_MULTIPV,
                        movetimeMs = DEEP_MOVETIME_MS,
                        modeTag = "deep"
                    )
                    deepEvals[fenIdx] = eval
                    return eval
                }

                for ((count, moveIdx) in criticalIndices.withIndex()) {
                    if (jobId != activeJobId) throw CancellationException("Cancelled")
                    val step = steps[moveIdx]
                    onProgress(
                        EngineAnalysisProgress(
                            currentPly = moveIdx + 1,
                            totalPlies = steps.size,
                            latestMoveSan = "${step.san} (deep ${count + 1}/${criticalIndices.size})"
                        )
                    )

                    val before = getDeepEval(moveIdx)
                    val after = getDeepEval(moveIdx + 1)

                    val isBestMove = before.bestMoveUci.equals(step.uci, ignoreCase = true)
                    val evalBeforeMover = before.topScoreCp
                    val mateBefore = before.topMateIn

                    val evalAfterMover: Int
                    val mateAfter: Int?
                    if (isBestMove) {
                        evalAfterMover = evalBeforeMover
                        mateAfter = mateBefore
                    } else {
                        evalAfterMover = -after.topScoreCp
                        mateAfter = after.topMateIn?.let { -it }
                    }

                    val moverRating = if (step.ply % 2 == 1) {
                        game.whiteRating ?: playerRating
                    } else {
                        game.blackRating ?: playerRating
                    }

                    val classification = classifyMove(
                        step = step,
                        before = before,
                        after = after,
                        isBestMove = isBestMove,
                        evalBeforeMover = evalBeforeMover,
                        evalAfterMover = evalAfterMover,
                        mateBefore = mateBefore,
                        mateAfter = mateAfter,
                        isBookMove = analyses[moveIdx].isBookMove,
                        isForcedMove = step.isForced,
                        rating = moverRating
                    )

                    val cpLoss = computeCpLoss(evalBeforeMover, mateBefore, evalAfterMover, mateAfter)
                    val winProbLoss = WinProbability.loss(
                        evalBeforeMover, mateBefore, evalAfterMover, mateAfter, moverRating
                    )
                    val accuracy = when {
                        step.isForced || analyses[moveIdx].isBookMove -> 100.0
                        isBestMove -> 100.0
                        else -> AccuracyCalculator.perMove(
                            evalBeforeMover, mateBefore, evalAfterMover, mateAfter, moverRating
                        )
                    }

                    analyses[moveIdx] = analyses[moveIdx].copy(
                        evalBeforeCp = evalBeforeMover,
                        evalAfterCp = evalAfterMover,
                        mateInBefore = mateBefore,
                        mateInAfter = mateAfter,
                        bestMoveUci = before.bestMoveUci.takeIf { it.isNotBlank() },
                        bestEvalCp = before.bestLine?.effectiveCp,
                        bestMateIn = before.bestLine?.mateIn,
                        alternativeMoves = before.alternatives,
                        classification = classification,
                        cpLoss = cpLoss,
                        winProbLoss = winProbLoss,
                        accuracy = accuracy,
                        isBestMove = isBestMove
                    )
                }
            }
        }

        analyses
    }

    private fun computeCpLoss(
        evalBeforeMover: Int,
        mateBefore: Int?,
        evalAfterMover: Int,
        mateAfter: Int?
    ): Int {
        if (mateAfter != null && mateAfter >= 0) return 0
        if (mateBefore != null && mateBefore > 0) {
            return max(0, 10_000 - evalAfterMover).coerceAtMost(2_000)
        }
        if (mateAfter != null && mateAfter < 0) {
            return max(0, evalBeforeMover + 10_000).coerceAtMost(2_000)
        }
        return max(0, evalBeforeMover - evalAfterMover).coerceAtMost(2_000)
    }

    private fun classifyMove(
        step: RawStep,
        before: PositionEval,
        after: PositionEval,
        isBestMove: Boolean,
        evalBeforeMover: Int,
        evalAfterMover: Int,
        mateBefore: Int?,
        mateAfter: Int?,
        isBookMove: Boolean,
        isForcedMove: Boolean,
        rating: Int?
    ): MoveClassification {
        if (isBookMove) return MoveClassification.BOOK
        if (mateAfter != null && mateAfter >= 0) return MoveClassification.BEST

        val epLoss = WinProbability.loss(
            evalBeforeMover, mateBefore, evalAfterMover, mateAfter, rating
        )
        val g = generosity(rating)

        if (isBestMove) {
            if (isBrilliantCandidate(step, after, evalBeforeMover, mateAfter)) {
                return MoveClassification.BRILLIANT
            }
            if (isGreatCandidate(before, evalBeforeMover, g)) {
                return MoveClassification.GREAT
            }
            return MoveClassification.BEST
        }

        if (isMissCandidate(evalBeforeMover, evalAfterMover, epLoss, mateBefore, mateAfter)) {
            return MoveClassification.MISS
        }

        val base = when {
            epLoss <= 0.005 * g -> MoveClassification.EXCELLENT
            epLoss <= 0.02 * g -> MoveClassification.EXCELLENT
            epLoss <= 0.05 * g -> MoveClassification.GOOD
            epLoss <= 0.10 * g -> MoveClassification.INACCURACY
            epLoss <= 0.20 * g -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }

        if ((base == MoveClassification.GOOD || base == MoveClassification.EXCELLENT) &&
            isTrickyCandidate(step, evalBeforeMover, evalAfterMover, mateAfter)
        ) {
            return MoveClassification.TRICKY
        }

        return base
    }

    private fun isTrickyCandidate(
        step: RawStep,
        evalBeforeMover: Int,
        evalAfterMover: Int,
        mateAfter: Int?
    ): Boolean {
        if (mateAfter != null && mateAfter < 0) return false
        if (evalAfterMover < -80) return false

        val boardBefore = Board()
        boardBefore.loadFromFen(step.fenBefore)
        val movedPiece = boardBefore.getPiece(step.fromSq)
        if (movedPiece == Piece.NONE) return false
        if (FenUtils.pieceValue(movedPiece) < 2) return false

        val boardAfter = Board()
        boardAfter.loadFromFen(step.fenAfter)
        val opponent = FenUtils.sideToMove(step.fenAfter)

        val canCapture = try {
            boardAfter.legalMoves().any { m ->
                m.to == step.toSq &&
                        boardAfter.getPiece(m.from).pieceSide == opponent
            }
        } catch (_: Exception) {
            false
        }
        if (!canCapture) return false

        val moverSide = FenUtils.sideToMove(step.fenBefore)
        val oppKingSq = try {
            boardAfter.getKingSquare(opponent)
        } catch (_: Exception) {
            Square.NONE
        }
        val givesCheck = oppKingSq != Square.NONE &&
                FenUtils.isSquareAttackedBy(boardAfter, oppKingSq, moverSide)

        return givesCheck || evalAfterMover >= evalBeforeMover - 40
    }

    private fun generosity(rating: Int?): Double = when {
        rating == null -> 1.0
        rating < 1000 -> 1.30
        rating < 1300 -> 1.18
        rating < 1600 -> 1.10
        rating < 2000 -> 1.03
        else -> 1.0
    }

    private fun isBrilliantCandidate(
        step: RawStep,
        after: PositionEval,
        evalBeforeMover: Int,
        mateAfter: Int?
    ): Boolean {
        if (mateAfter != null && mateAfter < 0) return false
        if (evalBeforeMover > 480) return false
        if (evalBeforeMover < -800) return false

        val boardBefore = Board()
        boardBefore.loadFromFen(step.fenBefore)
        if (boardBefore.legalMoves().size <= 1) return false

        val movedPiece = boardBefore.getPiece(step.fromSq)
        if (movedPiece == Piece.NONE) return false
        if (FenUtils.pieceValue(movedPiece) < 2) return false

        val toLower = step.toSq.toString().lowercase(Locale.US)
        val pv1 = after.bestLine?.pv ?: emptyList()
        val bestReplyCaptures = (after.bestMoveUci.endsWith(toLower) && after.bestMoveUci.length >= 4) ||
                (pv1.firstOrNull()?.endsWith(toLower) == true)

        if (!bestReplyCaptures) return false

        val boardAfter = Board()
        boardAfter.loadFromFen(step.fenAfter)
        val moverSide = FenUtils.sideToMove(step.fenBefore)
        val matBefore = FenUtils.materialBalance(boardBefore)
        val matAfter = FenUtils.materialBalance(boardAfter)
        val delta = if (moverSide == Side.WHITE) matAfter - matBefore else matBefore - matAfter
        return delta <= -2
    }

    private fun isGreatCandidate(
        before: PositionEval,
        evalBeforeMover: Int,
        generosity: Double
    ): Boolean {
        val secondLine = before.lines.drop(1).firstOrNull() ?: return false

        val bestEp = WinProbability.fromEval(before.topScoreCp, before.topMateIn)
        val secondEp = WinProbability.fromEval(secondLine.effectiveCp, secondLine.mateIn)
        val epGap = max(0.0, bestEp - secondEp)

        val secondCp = secondLine.effectiveCp

        val uniqueWin = evalBeforeMover >= 140 && secondCp <= 50 && epGap >= 0.14 * generosity
        val uniqueSave = evalBeforeMover >= -40 && secondCp <= -250 && epGap >= 0.14 * generosity
        val hugeGap = epGap >= 0.26 * generosity && evalBeforeMover >= -150

        return uniqueWin || uniqueSave || hugeGap
    }

    private fun isMissCandidate(
        evalBeforeMover: Int,
        evalAfterMover: Int,
        epLoss: Double,
        mateBefore: Int?,
        mateAfter: Int?
    ): Boolean {
        if (mateBefore != null && mateBefore > 0 && (mateAfter == null || mateAfter <= 0)) {
            return true
        }
        val hadWinningChance = evalBeforeMover >= 200
        val droppedToEqualOrWorse = evalAfterMover <= 80
        val significantLoss = epLoss >= 0.10
        return hadWinningChance && droppedToEqualOrWorse && significantLoss
    }

    private data class RawStep(
        val ply: Int,
        val moveNumber: Int,
        val san: String,
        val uci: String,
        val fenBefore: String,
        val fenAfter: String,
        val fromSq: Square,
        val toSq: Square,
        val isForced: Boolean
    )

    private suspend fun sendRawUci(command: String) {
        withContext(Dispatchers.Main) {
            val wv = webView ?: return@withContext
            val escaped = command.replace("\\", "\\\\").replace("'", "\\'")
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