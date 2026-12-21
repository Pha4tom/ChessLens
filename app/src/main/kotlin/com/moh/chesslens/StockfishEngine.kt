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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
            mateIn > 0 -> 2000 - min(abs(mateIn), 20) * 50
            else -> -2000 + min(abs(mateIn), 20) * 50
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
        private const val ENGINE_VERSION = "sf19-lite-nodes"

        private const val FAST_NODES = 90_000L
        private const val DEEP_NODES = 700_000L
        private const val DEEP_NODES_18 = 900_000L
        private const val MAX_DEEP_POSITIONS = 45
        private const val MULTIPV = 3
        private const val HASH_MB = 64

        private const val HARD_TIMEOUT_MS = 15_000L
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
    private val fullEvalCache = android.util.LruCache<String, PositionEval>(512)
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
    private var currentDepth = 0
    private var currentMultiPv = MULTIPV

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

            sendRawUci("setoption name Hash value $HASH_MB")
            sendRawUci("setoption name Threads value 1")
            sendRawUci("setoption name MultiPV value $MULTIPV")
            sendRawUci("ucinewgame")
            sendRawUci("isready")
            withTimeout(10_000L) { readyOk.await() }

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
        nodes: Long = FAST_NODES,
        multiPv: Int = MULTIPV,
        modeTag: String = "fast",
        timeoutMs: Long = HARD_TIMEOUT_MS
    ): PositionEval = withContext(Dispatchers.IO) {
        val epd = OpeningBook.epd(fen)
        val fullKey = "$ENGINE_VERSION|$modeTag|$epd|n$nodes|p$multiPv"
        fullEvalCache.get(fullKey)?.let { return@withContext it }

        val cacheKey = "$ENGINE_VERSION|$modeTag|$epd|n$nodes|p$multiPv"
        db?.getCachedEval(cacheKey)?.let { cached ->
            val restored = PositionEval(
                fen = fen,
                bestMoveUci = cached.bestMoveUci,
                lines = listOf(
                    EngineLine(
                        multipv = 1,
                        depth = 0,
                        scoreCp = cached.evalCp,
                        mateIn = cached.mateIn,
                        pv = listOf(cached.bestMoveUci)
                    )
                )
            )
            fullEvalCache.put(fullKey, restored)
            return@withContext restored
        }

        ensureInitialized().getOrThrow()
        val result = runUciSearch(fen, nodes, multiPv, timeoutMs)
        fullEvalCache.put(fullKey, result)

        result.bestLine?.let { best ->
            val entry = FenEvalCache.Entry(
                bestMoveUci = best.bestMoveUci,
                evalCp = best.effectiveCp,
                mateIn = best.mateIn
            )
            memCache.put(epd, nodes.toInt(), multiPv, entry)
            db?.putCachedEval(cacheKey, entry)
        }
        result
    }

    private suspend fun runUciSearch(
        fen: String,
        nodes: Long,
        multiPv: Int,
        timeoutMs: Long
    ): PositionEval {
        while (searching.get()) delay(20)
        searching.set(true)

        val deferred = CompletableDeferred<PositionEval>()
        withContext(Dispatchers.Main) {
            currentFen = fen
            currentDepth = 0
            currentMultiPv = multiPv
            currentLines.clear()
            activeSearchDeferred = deferred

            sendRawUci("setoption name MultiPV value $multiPv")
            sendRawUci("position fen $fen")
            sendRawUci("go nodes $nodes")
        }

        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (_: TimeoutCancellationException) {
            withContext(Dispatchers.Main) { sendRawUci("stop") }
            try {
                withTimeout(1_500L) { deferred.await() }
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
        depth: Int = 13,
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
                        legalCount = legalCount
                    )
                )
            }
        }

        if (steps.isEmpty()) return@withContext emptyList()
        if (jobId != activeJobId) throw CancellationException("Cancelled")

        ensureInitialized().getOrThrow()

        val fens = mutableListOf(startFen)
        steps.forEach { fens.add(it.fenAfter) }

        val fastEvals = arrayOfNulls<PositionEval>(fens.size)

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
            fastEvals[idx] = analyzePosition(
                fen = fen,
                nodes = FAST_NODES,
                multiPv = MULTIPV,
                modeTag = "fast"
            )
        }

        val fastLoss = DoubleArray(steps.size)
        val fastGap = DoubleArray(steps.size)

        for (i in steps.indices) {
            val before = fastEvals[i]!!
            val after = fastEvals[i + 1]!!
            val step = steps[i]

            val epPv1 = epOfLine(before.bestLine)
            val epPv2 = before.lines.getOrNull(1)?.let { epOfLine(it) }
            val playedLine = before.lines.firstOrNull {
                it.bestMoveUci.equals(step.uci, ignoreCase = true)
            }
            val epPlayed = if (playedLine != null) {
                epOfLine(playedLine)
            } else {
                1.0 - epOfLine(after.bestLine)
            }

            fastLoss[i] = if (playedLine != null) {
                max(0.0, epPv1 - epPlayed)
            } else {
                max(0.005, epPv1 - epPlayed)
            }
            fastGap[i] = if (epPv2 != null) max(0.0, epPv1 - epPv2) else 0.0
        }

        val finalEvals = fastEvals.copyOf()

        if (depth > 13) {
            val deepNodes = if (depth >= 18) DEEP_NODES_18 else DEEP_NODES
            val scored = ArrayList<Pair<Int, Double>>()

            for (i in steps.indices) {
                val prev = if (i > 0) fastLoss[i - 1] else 0.0
                val sev = max(fastLoss[i], max(fastGap[i] * 0.6, prev * 0.5))
                val flagged = fastLoss[i] >= 0.04 ||
                        fastGap[i] >= 0.07 ||
                        prev >= 0.10 ||
                        (i > 0 && steps[i - 1].legalCount == 1 && fastLoss[i - 1] > 0.01)
                if (flagged) scored.add(i to sev)
            }

            val deepPositions = LinkedHashSet<Int>()
            for ((i, _) in scored.sortedByDescending { it.second }) {
                if (deepPositions.size + 2 > MAX_DEEP_POSITIONS) break
                deepPositions.add(i)
                deepPositions.add(i + 1)
            }

            val sortedDeep = deepPositions.sorted()
            for ((count, fenIdx) in sortedDeep.withIndex()) {
                if (jobId != activeJobId) throw CancellationException("Cancelled")
                val stepLabel = steps.getOrNull(min(fenIdx, steps.size - 1))?.san ?: "start"
                onProgress(
                    EngineAnalysisProgress(
                        currentPly = min(fenIdx + 1, steps.size),
                        totalPlies = steps.size,
                        latestMoveSan = "$stepLabel (deep ${count + 1}/${sortedDeep.size})"
                    )
                )
                finalEvals[fenIdx] = analyzePosition(
                    fen = fens[fenIdx],
                    nodes = deepNodes,
                    multiPv = MULTIPV,
                    modeTag = if (depth >= 18) "deep18" else "deep16"
                )
            }

            // Moves with only one end deepened fall back to fast pair so both sides match
            for (i in steps.indices) {
                val bothDeep = deepPositions.contains(i) && deepPositions.contains(i + 1)
                if (!bothDeep) {
                    finalEvals[i] = fastEvals[i]
                    finalEvals[i + 1] = fastEvals[i + 1]
                }
            }
        }

        val analyses = mutableListOf<MoveAnalysis>()
        val finalLosses = DoubleArray(steps.size)
        var inBook = true
        var prevOpponentLoss = 0.0

        for (i in steps.indices) {
            val step = steps[i]
            val before = finalEvals[i]!!
            val after = finalEvals[i + 1]!!

            val isBook = if (inBook) {
                val hit = OpeningBook.isBookPosition(step.fenAfter)
                if (!hit) inBook = false
                hit
            } else false

            val isForced = step.legalCount <= 1

            val beforeBoard = Board().apply { loadFromFen(step.fenBefore) }
            val movedPiece = beforeBoard.getPiece(step.fromSq)
            val movedValue = FenUtils.pieceValue(movedPiece)

            val epPv1 = epOfLine(before.bestLine)
            val epPv2 = before.lines.getOrNull(1)?.let { epOfLine(it) }
            val playedLine = before.lines.firstOrNull {
                it.bestMoveUci.equals(step.uci, ignoreCase = true)
            }
            val playedRank = playedLine?.multipv

            val epPlayedFromMultiPv = playedLine?.let { epOfLine(it) }
            val epAfterSearch = 1.0 - epOfLine(after.bestLine)

            val loss = when {
                isBook || isForced -> 0.0
                epPlayedFromMultiPv != null -> max(0.0, epPv1 - epPlayedFromMultiPv)
                else -> max(0.005, epPv1 - epAfterSearch)
            }
            finalLosses[i] = loss

            val epAfterMover = (epPv1 - loss).coerceIn(0.0, 1.0)
            val gap = if (epPv2 != null) max(0.0, epPv1 - epPv2) else 0.0

            val isBest = playedRank == 1 || (epPlayedFromMultiPv != null && loss <= 0.003)

            val evalBeforeMover = before.topScoreCp
            val mateBefore = before.topMateIn

            val evalAfterMover = when {
                playedLine != null -> playedLine.effectiveCp
                else -> -after.topScoreCp
            }
            val mateAfterMover = when {
                playedLine != null -> playedLine.mateIn
                after.topMateIn != null -> -after.topMateIn!!
                else -> null
            }

            val givesCheck = try {
                val afterBoard = Board().apply { loadFromFen(step.fenAfter) }
                val oppKing = afterBoard.getKingSquare(FenUtils.sideToMove(step.fenAfter))
                if (oppKing != Square.NONE) {
                    FenUtils.isSquareAttackedBy(
                        afterBoard, oppKing, FenUtils.sideToMove(step.fenBefore)
                    )
                } else false
            } catch (_: Exception) {
                false
            }

            val leavesEnPrise = try {
                val afterBoard = Board().apply { loadFromFen(step.fenAfter) }
                val opponent = FenUtils.sideToMove(step.fenAfter)
                afterBoard.legalMoves().any { m ->
                    m.to == step.toSq && afterBoard.getPiece(m.from).pieceSide == opponent
                }
            } catch (_: Exception) {
                false
            }

            val sacrificeConfirmed = movedValue >= 2 && try {
                val afterBoard = Board().apply { loadFromFen(step.fenAfter) }
                val toLower = step.toSq.toString().lowercase(Locale.US)
                val pvCaptures = after.bestMoveUci.endsWith(toLower) && after.bestMoveUci.length >= 4
                val matDelta = FenUtils.materialBalance(afterBoard) - FenUtils.materialBalance(beforeBoard)
                val moverSide = FenUtils.sideToMove(step.fenBefore)
                val deltaForMover = if (moverSide == Side.WHITE) matDelta else -matDelta
                pvCaptures && deltaForMover <= -2
            } catch (_: Exception) {
                false
            }

            val classification = when {
                isBook -> MoveClassification.BOOK
                mateAfterMover != null && mateAfterMover >= 0 -> MoveClassification.BEST
                isForced -> MoveClassification.BEST
                isBest && sacrificeConfirmed && epAfterMover >= 0.40 && epPv1 < 0.90 &&
                        evalBeforeMover < 500 && step.legalCount > 1 -> MoveClassification.BRILLIANT
                isBest && (
                    (gap >= 0.10 && epPv1 < 0.92) ||
                    (evalBeforeMover <= -150 && evalAfterMover >= -40) ||
                    (evalBeforeMover in -70..90 && evalAfterMover >= 160)
                ) -> MoveClassification.GREAT
                isBest -> MoveClassification.BEST
                else -> {
                    val missedMate = mateBefore != null && mateBefore > 0 &&
                            (mateAfterMover == null || mateAfterMover <= 0)
                    val failedToPunish = prevOpponentLoss >= 0.09 &&
                            epPv1 >= 0.60 && loss < 0.30 && loss >= 0.10
                    val bigMiss = evalBeforeMover >= 200 && evalAfterMover <= 80 && loss >= 0.10
                    if (missedMate || failedToPunish || bigMiss) {
                        MoveClassification.MISS
                    } else if (loss <= 0.095 && (givesCheck || leavesEnPrise) &&
                        evalAfterMover >= -90 && loss >= 0.025
                    ) {
                        MoveClassification.TRICKY
                    } else {
                        when {
                            loss <= 0.02 -> MoveClassification.EXCELLENT
                            loss <= 0.05 -> MoveClassification.GOOD
                            loss <= 0.10 -> MoveClassification.INACCURACY
                            loss <= 0.20 -> MoveClassification.MISTAKE
                            else -> MoveClassification.BLUNDER
                        }
                    }
                }
            }

            val cpLoss = when {
                mateAfterMover != null && mateAfterMover >= 0 -> 0
                isBook || isForced -> 0
                mateBefore != null && mateBefore > 0 && (mateAfterMover == null || mateAfterMover <= 0) -> 1000
                else -> max(0, evalBeforeMover - evalAfterMover).coerceAtMost(1000)
            }

            val accuracy = when {
                isBook || isForced -> 100.0
                isBest -> 100.0
                else -> AccuracyCalculator.perMoveFromEp(epPv1, epPv1 - loss)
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
                    mateInAfter = mateAfterMover,
                    bestMoveUci = before.bestMoveUci.takeIf { it.isNotBlank() },
                    bestEvalCp = before.bestLine?.effectiveCp,
                    bestMateIn = before.bestLine?.mateIn,
                    alternativeMoves = before.alternatives,
                    classification = classification,
                    cpLoss = cpLoss,
                    winProbLoss = loss,
                    accuracy = accuracy,
                    isBestMove = isBest,
                    isBookMove = isBook,
                    isForcedMove = isForced
                )
            )

            prevOpponentLoss = loss
        }

        analyses
    }

    private fun epOfLine(line: EngineLine?): Double {
        if (line == null) return 0.5
        return WinProbability.fromEval(line.scoreCp, line.mateIn)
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
        val legalCount: Int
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