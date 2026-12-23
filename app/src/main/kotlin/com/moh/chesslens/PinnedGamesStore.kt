package com.moh.chesslens

import android.content.Context

object PinnedGamesStore {
    private const val PREFS_NAME = "chesslens_prefs"
    private const val KEY_PINNED = "pinned_game_ids"

    fun getPinnedIds(context: Context): Set<Long> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_PINNED, emptySet()) ?: emptySet()
        return raw.mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun togglePin(context: Context, gameId: Long): Set<Long> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = getPinnedIds(context).toMutableSet()
        if (!updated.add(gameId)) updated.remove(gameId)
        prefs.edit().putStringSet(KEY_PINNED, updated.map { it.toString() }.toSet()).apply()
        return updated
    }
}
