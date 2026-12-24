package com.moh.chesslens

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

data class OpeningEntry(
    val eco: String,
    val name: String,
    val moves: List<String>
)

object OpeningBook {
    private const val MIN_COLUMNS = 3
    private const val COL_ECO = 0
    private const val COL_NAME = 1
    private const val COL_MOVES = 2
    private const val DEFAULT_MAX_BOOK_PLIES = 24
    private const val MOVE_SEPARATOR = " "
    private const val TAB_DELIMITER = "\t"

    private val entriesByLine = HashMap<String, OpeningEntry>()
    private val bookPrefixes = HashSet<String>()

    @Volatile
    private var isLoaded = false

    fun load(context: Context) {
        if (isLoaded) return
        synchronized(this) {
            if (isLoaded) return
            context.resources.openRawResource(R.raw.openings).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { rawLine ->
                        if (rawLine.isBlank()) return@forEach
                        val parts = rawLine.split(TAB_DELIMITER)
                        if (parts.size < MIN_COLUMNS) return@forEach
                        val eco = parts[COL_ECO].trim()
                        val name = parts[COL_NAME].trim()
                        // Normalized like game moves, or lines with + or # would never match.
                        val moveList = parts[COL_MOVES]
                            .trim()
                            .split(MOVE_SEPARATOR)
                            .filter { it.isNotBlank() }
                            .map { normalizeSan(it) }
                        if (moveList.isEmpty()) return@forEach
                        val key = moveList.joinToString(MOVE_SEPARATOR)
                        entriesByLine[key] = OpeningEntry(eco, name, moveList)
                        val builder = StringBuilder()
                        for (i in moveList.indices) {
                            if (i > 0) builder.append(MOVE_SEPARATOR)
                            builder.append(moveList[i])
                            bookPrefixes.add(builder.toString())
                        }
                    }
                }
            }
            isLoaded = true
        }
    }

    fun identifyOpening(sanMoves: List<String>): OpeningEntry? {
        if (sanMoves.isEmpty()) return null
        val limit = minOf(sanMoves.size, DEFAULT_MAX_BOOK_PLIES)
        var best: OpeningEntry? = null
        val builder = StringBuilder()
        for (i in 0 until limit) {
            if (i > 0) builder.append(MOVE_SEPARATOR)
            builder.append(normalizeSan(sanMoves[i]))
            val match = entriesByLine[builder.toString()]
            if (match != null) {
                best = match
            }
        }
        return best
    }

    fun isBookPrefix(sanMoves: List<String>, plyCount: Int): Boolean {
        if (plyCount <= 0 || plyCount > sanMoves.size || plyCount > DEFAULT_MAX_BOOK_PLIES) {
            return false
        }
        val key = sanMoves.take(plyCount)
            .joinToString(MOVE_SEPARATOR) { normalizeSan(it) }
        return bookPrefixes.contains(key)
    }

    private fun normalizeSan(san: String): String {
        return san.trim().replace("+", "").replace("#", "")
    }
}
