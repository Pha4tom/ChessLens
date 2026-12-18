package com.moh.chesslens

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class DatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "chesslens.db"
        private const val DB_VERSION = 1

        // Tables
        private const val TABLE_PROFILE = "user_profile"
        private const val TABLE_GAMES = "games"
        private const val TABLE_ANALYSES = "move_analyses"
        private const val TABLE_EVAL_CACHE = "eval_cache"

        // Profile columns
        private const val COL_ID = "id"
        private const val COL_USERNAME = "username"
        private const val COL_PLATFORM = "platform"
        private const val COL_LICHESS_TOKEN = "lichess_token"
        private const val COL_FIRST_LAUNCH = "is_first_launch"

        // Game columns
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

        // Analysis columns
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

        // Eval cache columns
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
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_ANALYSES")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_GAMES")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_EVAL_CACHE")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_PROFILE")
        onCreate(db)
    }

    // ─────────────────────────────────────────────────────────
    //  USER PROFILE
    // ─────────────────────────────────────────────────────────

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

    // ─────────────────────────────────────────────────────────
    //  GAMES
    // ─────────────────────────────────────────────────────────

    suspend fun insertGames(games: List<ChessGame>): List<Long> = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ids = games.map { game ->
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
                    put(COL_DATE, game.date)
                    put(COL_MOVES_JSON, movesToJson(game.moves))
                    put(COL_ANALYZED, if (game.analysis != null) 1 else 0)
                }
                db.insert(TABLE_GAMES, null, values)
            }
            db.setTransactionSuccessful()
            ids
        } finally {
            db.endTransaction()
        }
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

    // ─────────────────────────────────────────────────────────
    //  MOVE ANALYSES
    // ─────────────────────────────────────────────────────────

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

    // ─────────────────────────────────────────────────────────
    //  EVAL CACHE  (persistent LRU backing store)
    // ─────────────────────────────────────────────────────────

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

    // ─────────────────────────────────────────────────────────
    //  CURSOR / JSON HELPERS
    // ─────────────────────────────────────────────────────────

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

    private fun movesToJson(moves: List<String>): String =
        JSONArray(moves).toString()

    private fun listToJson(list: List<String>): String =
        JSONArray(list).toString()

    private fun jsonToList(json: String): List<String> {
        val array = JSONArray(json)
        return List(array.length()) { i -> array.optString(i) }
    }
}