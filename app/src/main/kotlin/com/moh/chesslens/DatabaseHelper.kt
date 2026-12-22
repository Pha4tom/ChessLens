package com.moh.chesslens

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

class DatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "chesslens.db"
        private const val DB_VERSION = 2

        private const val TABLE_PROFILE = "user_profile"
        private const val TABLE_GAMES = "games"
        private const val TABLE_ANALYSES = "move_analyses"
        private const val TABLE_EVAL_CACHE = "eval_cache"

        private const val COL_ID = "id"
        private const val COL_USERNAME = "username"
        private const val COL_PLATFORM = "platform"
        private const val COL_LICHESS_TOKEN = "lichess_token"
        private const val COL_FIRST_LAUNCH = "is_first_launch"

        private const val COL_GAME_ID = "id"
        private const val COL_GAME_PLATFORM = "platform"
        private const val COL_GAME_URL = "url"
        private const val COL_PGN = "pgn"
        private const val COL_WHITE = "white"
        private const val COL_BLACK = "black"
        private const val COL_WHITE_RATING = "white_rating"
        private const val COL_BLACK_RATING = "black_rating"
        private const val COL_RESULT = "result"
        private const val COL_TIME_CONTROL = "time_control"
        private const val COL_DATE = "date"
        private const val COL_MOVES_JSON = "moves_json"
        private const val COL_ANALYZED = "analyzed"

        private const val COL_ANALYSIS_ID = "id"
        private const val COL_FK_GAME_ID = "game_id"
        private const val COL_PLY = "ply"
        private const val COL_MOVE_NUMBER = "move_number"
        private const val COL_SAN = "san"
        private const val COL_UCI = "uci"
        private const val COL_FEN_BEFORE = "fen_before"
        private const val COL_FEN_AFTER = "fen_after"
        private const val COL_EVAL_BEFORE = "eval_before_cp"
        private const val COL_EVAL_AFTER = "eval_after_cp"
        private const val COL_MATE_BEFORE = "mate_before"
        private const val COL_MATE_AFTER = "mate_after"
        private const val COL_BEST_UCI = "best_move_uci"
        private const val COL_BEST_EVAL = "best_eval_cp"
        private const val COL_BEST_MATE = "best_mate_in"
        private const val COL_ALT_MOVES_JSON = "alternative_moves_json"
        private const val COL_CLASSIFICATION = "classification"
        private const val COL_CP_LOSS = "cp_loss"
        private const val COL_WIN_PROB_LOSS = "win_prob_loss"
        private const val COL_ACCURACY = "accuracy"
        private const val COL_IS_BEST = "is_best_move"

        private const val COL_CACHE_KEY = "cache_key"
        private const val COL_CACHE_BEST_UCI = "best_move_uci"
        private const val COL_CACHE_EVAL = "eval_cp"
        private const val COL_CACHE_MATE = "mate_in"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_PROFILE (
                $COL_ID INTEGER PRIMARY KEY,
                $COL_USERNAME TEXT NOT NULL DEFAULT '',
                $COL_PLATFORM TEXT NOT NULL DEFAULT 'CHESS_COM',
                $COL_LICHESS_TOKEN TEXT,
                $COL_FIRST_LAUNCH INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE $TABLE_GAMES (
                $COL_GAME_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_GAME_PLATFORM TEXT NOT NULL,
                $COL_GAME_URL TEXT NOT NULL DEFAULT '',
                $COL_PGN TEXT NOT NULL,
                $COL_WHITE TEXT NOT NULL DEFAULT '',
                $COL_BLACK TEXT NOT NULL DEFAULT '',
                $COL_WHITE_RATING INTEGER,
                $COL_BLACK_RATING INTEGER,
                $COL_RESULT TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_TIME_CONTROL TEXT NOT NULL DEFAULT '',
                $COL_DATE TEXT NOT NULL DEFAULT '',
                $COL_MOVES_JSON TEXT NOT NULL DEFAULT '[]',
                $COL_ANALYZED INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE $TABLE_ANALYSES (
                $COL_ANALYSIS_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_FK_GAME_ID INTEGER NOT NULL,
                $COL_PLY INTEGER NOT NULL,
                $COL_MOVE_NUMBER INTEGER NOT NULL,
                $COL_SAN TEXT NOT NULL,
                $COL_UCI TEXT NOT NULL,
                $COL_FEN_BEFORE TEXT NOT NULL,
                $COL_FEN_AFTER TEXT NOT NULL,
                $COL_EVAL_BEFORE INTEGER,
                $COL_EVAL_AFTER INTEGER,
                $COL_MATE_BEFORE INTEGER,
                $COL_MATE_AFTER INTEGER,
                $COL_BEST_UCI TEXT,
                $COL_BEST_EVAL INTEGER,
                $COL_BEST_MATE INTEGER,
                $COL_ALT_MOVES_JSON TEXT NOT NULL DEFAULT '[]',
                $COL_CLASSIFICATION TEXT NOT NULL,
                $COL_CP_LOSS INTEGER NOT NULL DEFAULT 0,
                $COL_WIN_PROB_LOSS REAL NOT NULL DEFAULT 0.0,
                $COL_ACCURACY REAL NOT NULL DEFAULT 100.0,
                $COL_IS_BEST INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY($COL_FK_GAME_ID) REFERENCES $TABLE_GAMES($COL_GAME_ID) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE $TABLE_EVAL_CACHE (
                $COL_CACHE_KEY TEXT PRIMARY KEY,
                $COL_CACHE_BEST_UCI TEXT NOT NULL,
                $COL_CACHE_EVAL INTEGER NOT NULL,
                $COL_CACHE_MATE INTEGER
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_analyses_game ON $TABLE_ANALYSES($COL_FK_GAME_ID)")
        db.execSQL("CREATE INDEX idx_games_date ON $TABLE_GAMES($COL_DATE)")
        db.execSQL("CREATE INDEX idx_games_url ON $TABLE_GAMES($COL_GAME_URL)")
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            try {
                normalizeAndDeduplicate(db)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun cleanupDatabase() = withContext(Dispatchers.IO) {
        val db = writableDatabase
        normalizeAndDeduplicate(db)
    }

    private fun normalizeAndDeduplicate(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            data class Row(
                val id: Long,
                val url: String,
                val pgn: String,
                val date: String,
                val analyzed: Int
            )

            val rows = mutableListOf<Row>()
            db.query(
                TABLE_GAMES,
                arrayOf(COL_GAME_ID, COL_GAME_URL, COL_PGN, COL_DATE, COL_ANALYZED),
                null, null, null, null, "$COL_GAME_ID ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    rows.add(
                        Row(
                            id = c.getLong(0),
                            url = c.getString(1) ?: "",
                            pgn = c.getString(2) ?: "",
                            date = c.getString(3) ?: "",
                            analyzed = c.getInt(4)
                        )
                    )
                }
            }

            for (r in rows) {
                val norm = normalizeDateString(r.date)
                if (norm != r.date) {
                    val v = ContentValues().apply { put(COL_DATE, norm) }
                    db.update(TABLE_GAMES, v, "$COL_GAME_ID = ?", arrayOf(r.id.toString()))
                }
            }

            val grouped = mutableMapOf<String, MutableList<Row>>()
            for (r in rows) {
                val key = if (r.url.isNotBlank()) "url:${r.url}" else "pgn:${r.pgn}"
                grouped.getOrPut(key) { mutableListOf() }.add(r)
            }

            for ((_, list) in grouped) {
                if (list.size <= 1) continue

                val keeper = list.sortedWith(
                    compareByDescending<Row> { it.analyzed }
                        .thenByDescending { !it.date.endsWith(" 00:00:00") }
                        .thenBy { it.id }
                ).first()

                for (dup in list) {
                    if (dup.id == keeper.id) continue
                    val keeperHasAnalyses = hasAnalyses(db, keeper.id)
                    if (!keeperHasAnalyses && hasAnalyses(db, dup.id)) {
                        val v = ContentValues().apply { put(COL_FK_GAME_ID, keeper.id) }
                        db.update(
                            TABLE_ANALYSES, v,
                            "$COL_FK_GAME_ID = ?", arrayOf(dup.id.toString())
                        )
                        val av = ContentValues().apply { put(COL_ANALYZED, 1) }
                        db.update(
                            TABLE_GAMES, av,
                            "$COL_GAME_ID = ?", arrayOf(keeper.id.toString())
                        )
                    }
                    db.delete(TABLE_GAMES, "$COL_GAME_ID = ?", arrayOf(dup.id.toString()))
                }
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun hasAnalyses(db: SQLiteDatabase, gameId: Long): Boolean {
        db.query(
            TABLE_ANALYSES,
            arrayOf(COL_ANALYSIS_ID),
            "$COL_FK_GAME_ID = ?",
            arrayOf(gameId.toString()),
            null, null, null, "1"
        ).use { c -> return c.moveToFirst() }
    }

    private fun normalizeDateString(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return formatTimestamp(System.currentTimeMillis())

        if (s.length >= 19 && s[4] == '-' && s[10] == ' ') {
            return s.substring(0, 19)
        }
        if (s.length >= 10 && s[4] == '-') {
            return s.substring(0, 10) + " 00:00:00"
        }
        if (s.length >= 10 && s[4] == '.') {
            return s.substring(0, 10).replace('.', '-') + " 00:00:00"
        }
        if (s.equals("Today", ignoreCase = true)) {
            return LocalDate.now().toString() + " 00:00:00"
        }
        if (s.equals("Yesterday", ignoreCase = true)) {
            return LocalDate.now().minusDays(1).toString() + " 00:00:00"
        }
        return formatTimestamp(System.currentTimeMillis())
    }

    private fun formatTimestamp(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return sdf.format(Date(epochMillis))
    }

    private fun findExistingGameId(db: SQLiteDatabase, url: String, pgn: String): Long? {
        val selection: String
        val args: Array<String>
        if (url.isNotBlank()) {
            selection = "$COL_GAME_URL = ?"
            args = arrayOf(url)
        } else {
            if (pgn.isBlank()) return null
            selection = "$COL_PGN = ?"
            args = arrayOf(pgn)
        }
        db.query(
            TABLE_GAMES, arrayOf(COL_GAME_ID), selection, args,
            null, null, "$COL_GAME_ID ASC", "1"
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
        }
    }

    private fun maybeUpgradeDate(db: SQLiteDatabase, gameId: Long, newDate: String) {
        db.query(
            TABLE_GAMES, arrayOf(COL_DATE), "$COL_GAME_ID = ?",
            arrayOf(gameId.toString()), null, null, null
        ).use { c ->
            if (c.moveToFirst()) {
                val old = c.getString(0) ?: ""
                val oldNorm = normalizeDateString(old)
                val newNorm = normalizeDateString(newDate)
                val oldHasTime = !oldNorm.endsWith(" 00:00:00")
                val newHasTime = !newNorm.endsWith(" 00:00:00")
                if ((!oldHasTime && newHasTime) || newNorm > oldNorm) {
                    val v = ContentValues().apply { put(COL_DATE, newNorm) }
                    db.update(TABLE_GAMES, v, "$COL_GAME_ID = ?", arrayOf(gameId.toString()))
                }
            }
        }
    }

    suspend fun getUserProfile(): UserProfile = withContext(Dispatchers.IO) {
        readableDatabase.query(
            TABLE_PROFILE, null, "$COL_ID = ?", arrayOf("1"),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                UserProfile(
                    username = cursor.getString(cursor.getColumnIndexOrThrow(COL_USERNAME)),
                    platform = Platform.entries.firstOrNull {
                        it.name == cursor.getString(cursor.getColumnIndexOrThrow(COL_PLATFORM))
                    } ?: Platform.CHESS_COM,
                    lichessToken = cursor.getStringOrNull(COL_LICHESS_TOKEN),
                    isFirstLaunch = cursor.getInt(cursor.getColumnIndexOrThrow(COL_FIRST_LAUNCH)) == 1
                )
            } else {
                UserProfile()
            }
        }
    }

    suspend fun saveUserProfile(profile: UserProfile) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(COL_ID, 1)
            put(COL_USERNAME, profile.username)
            put(COL_PLATFORM, profile.platform.name)
            put(COL_LICHESS_TOKEN, profile.lichessToken)
            put(COL_FIRST_LAUNCH, if (profile.isFirstLaunch) 1 else 0)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PROFILE, null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    suspend fun insertGames(games: List<ChessGame>): List<Long> = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val insertedIds = mutableListOf<Long>()
        val seenKeys = mutableSetOf<String>()

        db.beginTransaction()
        try {
            for (game in games) {
                val normDate = normalizeDateString(game.date)
                val key = if (game.url.isNotBlank()) "url:${game.url}" else "pgn:${game.pgn}"
                if (!seenKeys.add(key)) continue

                val existingId = findExistingGameId(db, game.url, game.pgn)
                if (existingId != null) {
                    maybeUpgradeDate(db, existingId, normDate)
                    insertedIds.add(existingId)
                    continue
                }

                val values = ContentValues().apply {
                    put(COL_GAME_PLATFORM, game.platform.name)
                    put(COL_GAME_URL, game.url)
                    put(COL_PGN, game.pgn)
                    put(COL_WHITE, game.white)
                    put(COL_BLACK, game.black)
                    put(COL_WHITE_RATING, game.whiteRating)
                    put(COL_BLACK_RATING, game.blackRating)
                    put(COL_RESULT, game.result.name)
                    put(COL_TIME_CONTROL, game.timeControl)
                    put(COL_DATE, normDate)
                    put(COL_MOVES_JSON, movesToJson(game.moves))
                    put(COL_ANALYZED, if (game.analysis != null) 1 else 0)
                }
                val id = db.insert(TABLE_GAMES, null, values)
                if (id > 0) insertedIds.add(id)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        insertedIds
    }

    suspend fun getAllGames(limit: Int = 100): List<ChessGame> = withContext(Dispatchers.IO) {
        val list = mutableListOf<ChessGame>()
        readableDatabase.query(
            TABLE_GAMES, null, null, null, null, null,
            "$COL_DATE DESC, $COL_GAME_ID DESC", limit.toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursor.toChessGame())
            }
        }
        list
    }

    suspend fun getAllAnalyzedGameIds(): List<Long> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<Long>()
        readableDatabase.query(
            TABLE_GAMES,
            arrayOf(COL_GAME_ID),
            "$COL_ANALYZED = ?",
            arrayOf("1"),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        ids
    }

    suspend fun getGameById(gameId: Long): ChessGame? = withContext(Dispatchers.IO) {
        readableDatabase.query(
            TABLE_GAMES, null, "$COL_GAME_ID = ?", arrayOf(gameId.toString()),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toChessGame() else null
        }
    }

    suspend fun deleteGame(gameId: Long) = withContext(Dispatchers.IO) {
        writableDatabase.delete(TABLE_GAMES, "$COL_GAME_ID = ?", arrayOf(gameId.toString()))
        Unit
    }

    suspend fun markGameAnalyzed(gameId: Long) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply { put(COL_ANALYZED, 1) }
        writableDatabase.update(
            TABLE_GAMES, values, "$COL_GAME_ID = ?", arrayOf(gameId.toString())
        )
        Unit
    }

    suspend fun saveMoveAnalyses(gameId: Long, analyses: List<MoveAnalysis>) =
        withContext(Dispatchers.IO) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_ANALYSES, "$COL_FK_GAME_ID = ?", arrayOf(gameId.toString()))
                analyses.forEach { a ->
                    val values = ContentValues().apply {
                        put(COL_FK_GAME_ID, gameId)
                        put(COL_PLY, a.ply)
                        put(COL_MOVE_NUMBER, a.moveNumber)
                        put(COL_SAN, a.san)
                        put(COL_UCI, a.uci)
                        put(COL_FEN_BEFORE, a.fenBefore)
                        put(COL_FEN_AFTER, a.fenAfter)
                        put(COL_EVAL_BEFORE, a.evalBeforeCp)
                        put(COL_EVAL_AFTER, a.evalAfterCp)
                        put(COL_MATE_BEFORE, a.mateInBefore)
                        put(COL_MATE_AFTER, a.mateInAfter)
                        put(COL_BEST_UCI, a.bestMoveUci)
                        put(COL_BEST_EVAL, a.bestEvalCp)
                        put(COL_BEST_MATE, a.bestMateIn)
                        put(COL_ALT_MOVES_JSON, listToJson(a.alternativeMoves))
                        put(COL_CLASSIFICATION, a.classification.name)
                        put(COL_CP_LOSS, a.cpLoss)
                        put(COL_WIN_PROB_LOSS, a.winProbLoss)
                        put(COL_ACCURACY, a.accuracy)
                        put(COL_IS_BEST, if (a.isBestMove) 1 else 0)
                    }
                    db.insert(TABLE_ANALYSES, null, values)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

    suspend fun getMoveAnalyses(gameId: Long): List<MoveAnalysis> =
        withContext(Dispatchers.IO) {
            val list = mutableListOf<MoveAnalysis>()
            readableDatabase.query(
                TABLE_ANALYSES, null, "$COL_FK_GAME_ID = ?", arrayOf(gameId.toString()),
                null, null, "$COL_PLY ASC"
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val classificationName =
                        cursor.getString(cursor.getColumnIndexOrThrow(COL_CLASSIFICATION))
                    list.add(
                        MoveAnalysis(
                            ply = cursor.getInt(cursor.getColumnIndexOrThrow(COL_PLY)),
                            moveNumber = cursor.getInt(cursor.getColumnIndexOrThrow(COL_MOVE_NUMBER)),
                            san = cursor.getString(cursor.getColumnIndexOrThrow(COL_SAN)),
                            uci = cursor.getString(cursor.getColumnIndexOrThrow(COL_UCI)),
                            fenBefore = cursor.getString(cursor.getColumnIndexOrThrow(COL_FEN_BEFORE)),
                            fenAfter = cursor.getString(cursor.getColumnIndexOrThrow(COL_FEN_AFTER)),
                            evalBeforeCp = cursor.getIntOrNull(COL_EVAL_BEFORE),
                            evalAfterCp = cursor.getIntOrNull(COL_EVAL_AFTER),
                            mateInBefore = cursor.getIntOrNull(COL_MATE_BEFORE),
                            mateInAfter = cursor.getIntOrNull(COL_MATE_AFTER),
                            bestMoveUci = cursor.getStringOrNull(COL_BEST_UCI),
                            bestEvalCp = cursor.getIntOrNull(COL_BEST_EVAL),
                            bestMateIn = cursor.getIntOrNull(COL_BEST_MATE),
                            alternativeMoves = jsonToList(
                                cursor.getStringOrNull(COL_ALT_MOVES_JSON) ?: "[]"
                            ),
                            classification = MoveClassification.entries.firstOrNull {
                                it.name == classificationName
                            } ?: MoveClassification.GOOD,
                            cpLoss = cursor.getInt(cursor.getColumnIndexOrThrow(COL_CP_LOSS)),
                            winProbLoss = cursor.getDouble(
                                cursor.getColumnIndexOrThrow(COL_WIN_PROB_LOSS)
                            ),
                            accuracy = cursor.getDouble(cursor.getColumnIndexOrThrow(COL_ACCURACY)),
                            isBestMove = cursor.getInt(cursor.getColumnIndexOrThrow(COL_IS_BEST)) == 1
                        )
                    )
                }
            }
            list
        }

    suspend fun getCachedEval(key: String): FenEvalCache.Entry? =
        withContext(Dispatchers.IO) {
            readableDatabase.query(
                TABLE_EVAL_CACHE, null, "$COL_CACHE_KEY = ?", arrayOf(key),
                null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    FenEvalCache.Entry(
                        bestMoveUci = cursor.getString(
                            cursor.getColumnIndexOrThrow(COL_CACHE_BEST_UCI)
                        ),
                        evalCp = cursor.getInt(cursor.getColumnIndexOrThrow(COL_CACHE_EVAL)),
                        mateIn = cursor.getIntOrNull(COL_CACHE_MATE)
                    )
                } else null
            }
        }

    suspend fun putCachedEval(key: String, entry: FenEvalCache.Entry) =
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(COL_CACHE_KEY, key)
                put(COL_CACHE_BEST_UCI, entry.bestMoveUci)
                put(COL_CACHE_EVAL, entry.evalCp)
                put(COL_CACHE_MATE, entry.mateIn)
            }
            writableDatabase.insertWithOnConflict(
                TABLE_EVAL_CACHE, null, values, SQLiteDatabase.CONFLICT_REPLACE
            )
        }

    suspend fun clearEvalCache() = withContext(Dispatchers.IO) {
        writableDatabase.delete(TABLE_EVAL_CACHE, null, null)
        Unit
    }

    private fun Cursor.toChessGame(): ChessGame {
        val platformName = getString(getColumnIndexOrThrow(COL_GAME_PLATFORM))
        val resultName = getString(getColumnIndexOrThrow(COL_RESULT))
        return ChessGame(
            id = getLong(getColumnIndexOrThrow(COL_GAME_ID)),
            platform = Platform.entries.firstOrNull { it.name == platformName }
                ?: Platform.MANUAL,
            url = getString(getColumnIndexOrThrow(COL_GAME_URL)),
            pgn = getString(getColumnIndexOrThrow(COL_PGN)),
            white = getString(getColumnIndexOrThrow(COL_WHITE)),
            black = getString(getColumnIndexOrThrow(COL_BLACK)),
            whiteRating = getIntOrNull(COL_WHITE_RATING),
            blackRating = getIntOrNull(COL_BLACK_RATING),
            result = GameResult.entries.firstOrNull { it.name == resultName }
                ?: GameResult.UNKNOWN,
            timeControl = getString(getColumnIndexOrThrow(COL_TIME_CONTROL)),
            date = getString(getColumnIndexOrThrow(COL_DATE)),
            moves = jsonToList(getStringOrNull(COL_MOVES_JSON) ?: "[]")
        )
    }

    private fun Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun movesToJson(moves: List<String>): String = JSONArray(moves).toString()
    private fun listToJson(list: List<String>): String = JSONArray(list).toString()
    private fun jsonToList(json: String): List<String> {
        val array = JSONArray(json)
        return List(array.length()) { i -> array.optString(i) }
    }
}