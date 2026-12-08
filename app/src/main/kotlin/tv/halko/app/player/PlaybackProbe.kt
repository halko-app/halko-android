// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks

/**
 * A debug build's window on the player, for scripted playback checks on an emulator. Release builds never start it
 * ([start] checks `BuildConfig.DEBUG`, a constant, so the code is removed from them).
 *
 * Every [INTERVAL_MS] while a title is open it writes one line under the log tag [TAG]:
 *
 *     ref=<source>/<id> state=Ready playing=true pos=61234 dur=5400000 mode=direct height=1080 audio=1/3:eng:eac3:6ch subs=off quality=original
 *
 * and it takes commands by broadcast (`adb shell am broadcast -a tv.halko.app.debug.PLAYER --es cmd <command>`):
 * `audio-next`, `subs-next`, `subs-off`, `quality:<kbps>` or `quality:original`, `seek:<ms>`, `pause`, `play`, and on live
 * TV `channel-next`.
 */
internal class PlaybackProbe(
    private val context: Context,
    private val status: () -> Status,
    private val player: () -> Player?,
    private val setQuality: (Int?) -> Unit = {},
    /** Live TV only: moves [Int] channels up or down. */
    private val zap: ((Int) -> Unit)? = null,
) {
    /** What the probe reports besides the player itself. */
    data class Status(val ref: String, val state: String, val transcoding: Boolean?, val quality: String, val error: String?)

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private val tick = object : Runnable {
        override fun run() {
            Log.i(TAG, line())
            main.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start() {
        if (!tv.halko.app.BuildConfig.DEBUG || receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val cmd = intent.getStringExtra("cmd").orEmpty()
                Log.i(TAG, "cmd=$cmd result=" + runCatching { run(cmd) }.fold({ it }, { "error:${it.message}" }))
            }
        }
        ContextCompat.registerReceiver(context, r, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED)
        receiver = r
        main.post(tick)
    }

    fun stop() {
        main.removeCallbacks(tick)
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    private fun run(cmd: String): String {
        val p = player() ?: return "no player"
        return when {
            cmd == "audio-next" -> next(p, C.TRACK_TYPE_AUDIO)
            cmd == "subs-next" -> next(p, C.TRACK_TYPE_TEXT)
            cmd == "subs-off" -> {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                "ok"
            }
            cmd.startsWith("quality:") -> {
                setQuality(cmd.substringAfter(':').toIntOrNull())
                "ok"
            }
            cmd.startsWith("seek:") -> cmd.substringAfter(':').toLongOrNull()?.let { p.seekTo(it); "ok" } ?: "bad position"
            cmd == "channel-next" -> zap?.let { it(1); "ok" } ?: "not live"
            cmd == "pause" -> { p.pause(); "ok" }
            cmd == "play" -> { p.play(); "ok" }
            else -> "unknown"
        }
    }

    /** Selects the next playable track of [type] after the one in use, wrapping round. */
    private fun next(p: Player, type: Int): String {
        val choices = choices(p.currentTracks, type)
        if (choices.isEmpty()) return "no tracks"
        val current = choices.indexOfFirst { it.third }
        val (group, index) = choices[(current + 1) % choices.size].let { it.first to it.second }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
        return "track ${(current + 1) % choices.size + 1}/${choices.size}"
    }

    private fun line(): String {
        val s = status()
        val p = player()
        val video = p?.videoSize?.height?.takeIf { it > 0 }
        return buildString {
            append("ref=").append(s.ref)
            append(" state=").append(s.state)
            append(" playing=").append(p?.isPlaying ?: false)
            append(" pos=").append(p?.currentPosition ?: -1)
            append(" dur=").append(p?.duration?.takeIf { it != C.TIME_UNSET } ?: -1)
            append(" mode=").append(when (s.transcoding) { true -> "convert"; false -> "direct"; null -> "-" })
            append(" height=").append(video ?: "-")
            append(" audio=").append(p?.let { track(it.currentTracks, C.TRACK_TYPE_AUDIO) } ?: "-")
            append(" subs=").append(p?.let { track(it.currentTracks, C.TRACK_TYPE_TEXT) } ?: "-")
            append(" quality=").append(s.quality)
            s.error?.let { append(" error=").append(it.replace(' ', '_')) }
            // The failing request's path only (no address, no query), to tell which request a server refused.
            generateSequence(p?.playerError as Throwable?) { it.cause }
                .filterIsInstance<androidx.media3.datasource.HttpDataSource.HttpDataSourceException>()
                .firstOrNull()?.let { append(" failed=").append(it.dataSpec.uri.path) }
        }
    }

    companion object {
        const val TAG = "HalkoProbe"
        const val ACTION = "tv.halko.app.debug.PLAYER"
        private const val INTERVAL_MS = 2_000L

        /** Each playable track of [type]: its group, its place in the group, and whether it is in use. */
        internal fun choices(tracks: Tracks, type: Int): List<Triple<Tracks.Group, Int, Boolean>> =
            tracks.groups.filter { it.type == type }.flatMap { g ->
                (0 until g.length).filter { g.isTrackSupported(it) }.map { Triple(g, it, g.isTrackSelected(it)) }
            }

        /** "2/3:eng:eac3:6ch" for the track in use (its place among the playable ones), or "off". */
        internal fun track(tracks: Tracks, type: Int): String = trackLine(
            choices(tracks, type).map { (group, i, selected) ->
                val f = group.getTrackFormat(i)
                TrackEntry(f.language, (f.codecs ?: f.sampleMimeType?.substringAfter('/'))?.substringBefore('.'), f.channelCount, selected)
            },
        )

        /** One playable track, as the state line describes it. */
        internal data class TrackEntry(val language: String?, val codec: String?, val channels: Int, val selected: Boolean)

        internal fun trackLine(all: List<TrackEntry>): String {
            val i = all.indexOfFirst { it.selected }
            if (i < 0) return "off"
            val t = all[i]
            val channels = t.channels.takeIf { it > 0 }?.let { "${it}ch" }
            return listOfNotNull("${i + 1}/${all.size}", t.language, t.codec, channels).joinToString(":")
        }
    }
}
