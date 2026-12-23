package com.moh.chesslens

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import java.util.concurrent.ConcurrentHashMap

class ChessSoundPlayer(private val context: Context) {
    private val loadedIds = ConcurrentHashMap.newKeySet<Int>()

    private val audioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(audioAttrs)
        .build()
        .apply {
            setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) loadedIds.add(sampleId)
            }
        }

    private val moveId = pool.load(context, R.raw.sound_move, 1)
    private val captureId = pool.load(context, R.raw.sound_capture, 1)
    private val checkId = pool.load(context, R.raw.sound_check, 1)
    private val castleId = pool.load(context, R.raw.sound_castle, 1)
    private val promoteId = pool.load(context, R.raw.sound_promote, 1)

    fun playForSan(san: String?) {
    if (san.isNullOrBlank()) return
    val (soundId, resId) = when {
        san.contains('+') || san.contains('#') -> checkId to R.raw.sound_check
        san.contains('=') -> promoteId to R.raw.sound_promote
        san.startsWith("O-O") -> castleId to R.raw.sound_castle
        san.contains('x') -> captureId to R.raw.sound_capture
        else -> moveId to R.raw.sound_move
    }
    if (loadedIds.contains(soundId)) {
        pool.play(soundId, 1f, 1f, 1, 0, 1f)
    } else {
        playFallback(resId)
    }
}


    private fun playFallback(resId: Int) {
        try {
            val mp = MediaPlayer.create(context, resId) ?: return
            mp.setAudioAttributes(audioAttrs)
            mp.setOnCompletionListener { it.release() }
            mp.start()
        } catch (_: Exception) {}
    }

    fun release() {
        loadedIds.clear()
        pool.release()
    }
}
