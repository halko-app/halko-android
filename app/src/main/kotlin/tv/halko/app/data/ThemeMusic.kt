// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Theme tunes on title pages. One tune per show: moving between a show, its seasons and episodes keeps it going.
 * It fades in quietly, fades out when the last page for that show goes away, and plays once.
 * Call from the main thread.
 */
class ThemeMusic(
    private val context: Context,
    /** Where an address of a server's is asked for now ([SecondAddresses]). */
    private val addressInUse: (String) -> String = { it },
) {
    private val scope = MainScope()
    private var player: ExoPlayer? = null
    private var current: String? = null
    private var job: Job? = null
    private var stopping: Job? = null
    /** Pages showing each key; a page opening before the previous one closes (navigation) mustn't stop the tune. */
    private val holders = HashMap<String, Int>()

    /** A page for [key] (a show or film) is showing. [resolve] gives the tune's URL, or null for none. */
    fun hold(key: String, resolve: suspend () -> String?) {
        holders[key] = (holders[key] ?: 0) + 1
        if (key == current) {
            stopping?.cancel()
            return
        }
        stopping?.cancel()
        job?.cancel()
        current = key
        job = scope.launch {
            fade(to = 0f, ms = FADE_OUT_MS)
            player?.stop()
            val url = runCatching { resolve() }.getOrNull() ?: return@launch
            val p = player ?: build().also { player = it }
            p.volume = 0f
            p.setMediaItem(MediaItem.fromUri(addressInUse(url)))
            p.prepare()
            p.play()
            fade(to = VOLUME, ms = FADE_IN_MS)
        }
    }

    /** The page for [key] is gone. The tune stops shortly after unless another page for it takes over. */
    fun release(key: String) {
        val left = ((holders[key] ?: 1) - 1).coerceAtLeast(0)
        if (left == 0) holders.remove(key) else holders[key] = left
        if (key != current || left > 0) return
        stopping?.cancel()
        stopping = scope.launch {
            delay(HANDOVER_MS)
            stop()
        }
    }

    /** Stops straight away (leaving the app, playback starting, the setting turned off). */
    fun stop() {
        job?.cancel()
        current = null
        job = scope.launch {
            fade(to = 0f, ms = FADE_OUT_MS)
            player?.release()
            player = null
        }
    }

    private suspend fun fade(to: Float, ms: Long) {
        val p = player ?: return
        val from = p.volume
        val steps = (ms / STEP_MS).coerceAtLeast(1)
        for (i in 1..steps) {
            p.volume = from + (to - from) * i / steps
            delay(STEP_MS)
        }
    }

    private fun build(): ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ false,
        )
        .build()
        .apply { repeatMode = Player.REPEAT_MODE_OFF }

    private companion object {
        const val VOLUME = 0.35f
        const val FADE_IN_MS = 1_500L
        const val FADE_OUT_MS = 600L
        const val STEP_MS = 50L
        const val HANDOVER_MS = 500L
    }
}
