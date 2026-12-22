package com.moh.chesslens

import android.content.Context
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.move.MoveList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class ChessApiClient(private val context: Context) {

    private val userAgent = "ChessLens/1.0 (Android)"

    suspend fun fetchGames(
        platform: Platform,
        username: String,
        limit: Int = 30,
        lichessToken: String? = null
    ): Result<List<ChessGame>> = withContext(Dispatchers.IO) {
        try {
            val cleanUser = username.trim().removePrefix("@")
            if (cleanUser.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Username is empty"))
            }
            val games = when (platform) {
                Platform.CHESS_COM -> fetchChessComGames(cleanUser, limit)
                Platform.LICHESS -> fetchLichessGames(cleanUser, limit, lichessToken)
                Platform.MANUAL -> emptyList()
            }
            Result.success(games)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchChessComGames(username: String, limit: Int): List<ChessGame> =
        withContext(Dispatchers.IO) {
            val archivesUrl =
                "https://api.chess.com/pub/player/${username.lowercase(Locale.US)}/games/archives"
            val archivesJson = JSONObject(
                httpGet(archivesUrl, mapOf("User-Agent" to userAgent))
            )
            val archives = archivesJson.optJSONArray("archives") ?: return@withContext emptyList()

            val urls = (0 until archives.length()).map { archives.getString(it) }
            val collected = mutableListOf<ChessGame>()
            val seenUrls = mutableSetOf<String>()

            for (archiveUrl in urls.asReversed()) {
                if (collected.size >= limit) break
                try {
                    val monthJson = JSONObject(
                        httpGet(archiveUrl, mapOf("User-Agent" to userAgent))
                    )
                    val gamesArray = monthJson.optJSONArray("games") ?: continue

                    for (i in gamesArray.length() - 1 downTo 0) {
                        if (collected.size >= limit) break
                        val obj = gamesArray.getJSONObject(i)
                        val pgn = obj.optString("pgn", "")
                        if (pgn.isBlank()) continue

                        val url = obj.optString("url", "")
                        val dedupKey = url.ifBlank { pgn }
                        if (!seenUrls.add(dedupKey)) continue

                        val timeControl = obj.optString("time_control", "")
                        val endTime = obj.optLong("end_time", 0L)
                        val whiteObj = obj.optJSONObject("white")
                        val blackObj = obj.optJSONObject("black")

                        val parsed = try {
                            PgnParser.parse(pgn, context.cacheDir)
                        } catch (_: Exception) {
                            null
                        }

                        val whiteName = parsed?.white
                            ?.takeIf { it.isNotBlank() && it != "Unknown" }
                            ?: whiteObj?.optString("username", "White") ?: "White"
                        val blackName = parsed?.black
                            ?.takeIf { it.isNotBlank() && it != "Unknown" }
                            ?: blackObj?.optString("username", "Black") ?: "Black"

                        val whiteRating = parsed?.whiteRating
                            ?: whiteObj?.optInt("rating", 0)?.takeIf { it > 0 }
                        val blackRating = parsed?.blackRating
                            ?: blackObj?.optInt("rating", 0)?.takeIf { it > 0 }

                        val dateStr = when {
                            endTime > 0L -> formatTimestamp(endTime * 1000L)
                            parsed?.date?.isNotBlank() == true -> normalizePgnDate(parsed.date)
                            else -> formatTimestamp(System.currentTimeMillis())
                        }

                        collected.add(
                            ChessGame(
                                platform = Platform.CHESS_COM,
                                url = url,
                                pgn = pgn,
                                white = whiteName,
                                black = blackName,
                                whiteRating = whiteRating,
                                blackRating = blackRating,
                                result = parsed?.result ?: GameResult.UNKNOWN,
                                timeControl = parsed?.timeControl?.takeIf { it.isNotBlank() }
                                    ?: timeControl,
                                date = dateStr,
                                moves = parsed?.movesSan ?: emptyList()
                            )
                        )
                    }
                } catch (_: Exception) {
                }
            }
            collected
        }

    suspend fun fetchLichessGames(
        username: String,
        limit: Int,
        token: String? = null
    ): List<ChessGame> = withContext(Dispatchers.IO) {
        val url = "https://lichess.org/api/games/user/${username.lowercase(Locale.US)}" +
                "?max=$limit&pgnInJson=true&clocks=false&evals=false&opening=false"

        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Accept" to "application/x-ndjson"
        )
        if (!token.isNullOrBlank()) {
            headers["Authorization"] = "Bearer ${token.trim()}"
        }

        val raw = httpGet(url, headers)
        val lines = raw.split("\n").filter { it.isNotBlank() }
        val games = mutableListOf<ChessGame>()
        val seenIds = mutableSetOf<String>()

        for (line in lines) {
            if (games.size >= limit) break
            try {
                val obj = JSONObject(line)
                val pgn = obj.optString("pgn", "")
                if (pgn.isBlank()) continue

                val id = obj.optString("id", "")
                val dedupKey = id.ifBlank { pgn }
                if (!seenIds.add(dedupKey)) continue

                val gameUrl = if (id.isNotBlank()) "https://lichess.org/$id" else ""
                val createdAt = obj.optLong("createdAt", 0L)
                val players = obj.optJSONObject("players")
                val whiteObj = players?.optJSONObject("white")
                val blackObj = players?.optJSONObject("black")

                val whiteUser = whiteObj?.optJSONObject("user")?.optString("name", "")
                    ?.takeIf { it.isNotBlank() }
                    ?: whiteObj?.optString("aiLevel", "")?.let { "Stockfish $it" }
                    ?: "White"
                val blackUser = blackObj?.optJSONObject("user")?.optString("name", "")
                    ?.takeIf { it.isNotBlank() }
                    ?: blackObj?.optString("aiLevel", "")?.let { "Stockfish $it" }
                    ?: "Black"

                val whiteRating = whiteObj?.optInt("rating", 0)?.takeIf { it > 0 }
                val blackRating = blackObj?.optInt("rating", 0)?.takeIf { it > 0 }

                val parsed = try {
                    PgnParser.parse(pgn, context.cacheDir)
                } catch (_: Exception) {
                    null
                }

                val dateStr = when {
                    createdAt > 0L -> formatTimestamp(createdAt)
                    parsed?.date?.isNotBlank() == true -> normalizePgnDate(parsed.date)
                    else -> formatTimestamp(System.currentTimeMillis())
                }

                games.add(
                    ChessGame(
                        platform = Platform.LICHESS,
                        url = gameUrl,
                        pgn = pgn,
                        white = parsed?.white ?: whiteUser,
                        black = parsed?.black ?: blackUser,
                        whiteRating = parsed?.whiteRating ?: whiteRating,
                        blackRating = parsed?.blackRating ?: blackRating,
                        result = parsed?.result ?: GameResult.UNKNOWN,
                        timeControl = parsed?.timeControl?.takeIf { it.isNotBlank() }
                            ?: obj.optString("speed", ""),
                        date = dateStr,
                        moves = parsed?.movesSan ?: emptyList()
                    )
                )
            } catch (_: Exception) {
            }
        }
        games
    }

    fun parseManualPgn(pgn: String): ChessGame {
        val trimmed = pgn.trim()
        val parsed = try {
            PgnParser.parse(trimmed, context.cacheDir)
        } catch (_: Exception) {
            null
        }
        return ChessGame(
            platform = Platform.MANUAL,
            url = "",
            pgn = trimmed,
            white = parsed?.white ?: "White",
            black = parsed?.black ?: "Black",
            whiteRating = parsed?.whiteRating,
            blackRating = parsed?.blackRating,
            result = parsed?.result ?: GameResult.UNKNOWN,
            timeControl = parsed?.timeControl ?: "",
            date = parsed?.date?.takeIf { it.isNotBlank() }?.let { normalizePgnDate(it) }
                ?: formatTimestamp(System.currentTimeMillis()),
            moves = parsed?.movesSan ?: extractMovesFallback(trimmed)
        )
    }

    fun buildProvisionalAnalyses(game: ChessGame): List<MoveAnalysis> {
        val sanMoves = game.moves.ifEmpty { PgnParser.extractMovesSafe(game.pgn) }
        if (sanMoves.isEmpty()) return emptyList()

        val result = mutableListOf<MoveAnalysis>()
        val board = Board()
        var whiteCp = 20

        val moveList = try {
            MoveList().apply { loadFromSan(sanMoves.joinToString(" ")) }
        } catch (_: Exception) {
            null
        }

        if (moveList != null && moveList.size == sanMoves.size) {
            moveList.forEachIndexed { idx, move ->
                val ply = idx + 1
                val fenBefore = board.fen
                val side = FenUtils.sideToMove(fenBefore)
                val uci = move.from.toString().lowercase(Locale.US) +
                        move.to.toString().lowercase(Locale.US)

                try {
                    board.doMove(move)
                } catch (_: Exception) {
                    return@forEachIndexed
                }
                val fenAfter = board.fen
                val san = sanMoves.getOrElse(idx) { uci }

                val evalBeforeSide = if (side == Side.WHITE) whiteCp else -whiteCp
                val delta = when {
                    ply % 14 == 0 -> -120
                    ply % 9 == 0 -> -75
                    ply % 5 == 0 -> -30
                    else -> 6
                }
                val evalAfterSide = evalBeforeSide + delta
                val nextWhiteCp = if (side == Side.WHITE) evalAfterSide else -evalAfterSide
                whiteCp = nextWhiteCp.coerceIn(-800, 800)

                val isBest = abs(delta) <= 10
                val cls = when {
                    ply <= 6 -> MoveClassification.BOOK
                    delta <= -100 -> MoveClassification.BLUNDER
                    delta <= -60 -> MoveClassification.MISTAKE
                    delta <= -25 -> MoveClassification.INACCURACY
                    isBest -> MoveClassification.BEST
                    else -> MoveClassification.GOOD
                }

                val evalBeforeForLoss = evalBeforeSide
                val evalAfterForLoss = evalBeforeForLoss - delta
                val lossProb = WinProbability.loss(evalBeforeForLoss, evalAfterForLoss)
                val acc = AccuracyCalculator.perMove(evalBeforeForLoss, evalAfterForLoss)

                result.add(
                    MoveAnalysis(
                        ply = ply,
                        moveNumber = (ply + 1) / 2,
                        san = san,
                        uci = uci,
                        fenBefore = fenBefore,
                        fenAfter = fenAfter,
                        evalBeforeCp = evalBeforeForLoss,
                        evalAfterCp = evalAfterForLoss,
                        mateInBefore = null,
                        mateInAfter = null,
                        bestMoveUci = uci,
                        bestEvalCp = evalBeforeForLoss,
                        bestMateIn = null,
                        alternativeMoves = emptyList(),
                        classification = cls,
                        cpLoss = abs(delta),
                        winProbLoss = lossProb,
                        accuracy = acc,
                        isBestMove = isBest
                    )
                )
            }
        }
        return result
    }
    fun buildPlaceholderAnalyses(game: ChessGame): List<MoveAnalysis> {
    val sanMoves = game.moves.ifEmpty { PgnParser.extractMovesSafe(game.pgn) }
    if (sanMoves.isEmpty()) return emptyList()

    val result = mutableListOf<MoveAnalysis>()
    val board = Board()
    val moveList = try {
        MoveList().apply { loadFromSan(sanMoves.joinToString(" ")) }
    } catch (_: Exception) { null }

    if (moveList != null && moveList.size == sanMoves.size) {
        moveList.forEachIndexed { idx, move ->
            val ply = idx + 1
            val fenBefore = board.fen
            val uci = move.from.toString().lowercase(Locale.US) +
                    move.to.toString().lowercase(Locale.US)
            try { board.doMove(move) } catch (_: Exception) { return@forEachIndexed }
            val fenAfter = board.fen
            val san = sanMoves.getOrElse(idx) { uci }
            result.add(
                MoveAnalysis(
                    ply = ply,
                    moveNumber = (ply + 1) / 2,
                    san = san,
                    uci = uci,
                    fenBefore = fenBefore,
                    fenAfter = fenAfter,
                    classification = MoveClassification.UNANALYZED,
                    accuracy = 0.0,
                    isAnalyzed = false
                )
            )
        }
    }
    return result
}

    private fun httpGet(urlString: String, headers: Map<String, String>): String {
        val url = URL(urlString)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${body.take(200)}")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun formatTimestamp(epochMillis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .format(Date(epochMillis))
    }

    private fun normalizePgnDate(raw: String): String {
        val s = raw.trim()
        if (s.length >= 19 && s[4] == '-' && s[10] == ' ') return s.substring(0, 19)
        if (s.length >= 10 && s[4] == '-') return s.substring(0, 10) + " 00:00:00"
        if (s.length >= 10 && s[4] == '.') {
            return s.substring(0, 10).replace('.', '-') + " 00:00:00"
        }
        return formatTimestamp(System.currentTimeMillis())
    }

    private fun extractMovesFallback(pgn: String): List<String> {
        return try {
            PgnParser.extractMoves(pgn)
        } catch (_: Exception) {
            val text = pgn.lines()
                .filterNot { it.trim().startsWith("[") }
                .joinToString(" ")
                .replace(Regex("\\{[^}]*\\}"), "")
                .replace(Regex("\\d+\\.+"), " ")
                .replace(Regex("[?!]+"), "")
                .trim()
            if (text.isBlank()) emptyList()
            else text.split(Regex("\\s+"))
                .filter { it.isNotBlank() && it != "1-0" && it != "0-1" && it != "1/2-1/2" && it != "*" }
        }
    }
}

private fun PgnParser.extractMovesSafe(pgn: String): List<String> {
    return try {
        extractMoves(pgn)
    } catch (_: Exception) {
        emptyList()
    }
}