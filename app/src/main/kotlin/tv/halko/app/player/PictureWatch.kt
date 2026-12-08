// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * Notices a stream whose picture never appears while its sound plays: a video track no decoder here takes (the player
 * drops it without an error), or one a decoder took but never showed a frame from. Either is then handled as a
 * decoder failure. Only time spent playing counts, so buffering and pauses don't run the clock down.
 */
class PictureWatch(private val limitMs: Long = LIMIT_MS) {

    /** What the stream's tracks say about its picture. */
    enum class Video {
        /** No tracks known yet, or the stream has no picture (sound only). */
        NONE,
        /** The stream has a picture but no video track was chosen: nothing will show. */
        DROPPED,
        /** A video track is playing; its first frame is awaited. */
        CHOSEN,
    }

    private var video = Video.NONE
    private var shown = false
    private var given = false
    private var playedMs = 0L
    private var playingSince: Long? = null

    /** A new stream: start again. */
    fun restart() {
        video = Video.NONE
        shown = false
        given = false
        playedMs = 0L
        playingSince = null
    }

    fun tracks(video: Video) {
        this.video = video
    }

    /** The first frame was shown. */
    fun shown() {
        shown = true
    }

    fun playing(playing: Boolean, nowMs: Long) {
        playingSince?.let { playedMs += nowMs - it }
        playingSince = if (playing) nowMs else null
    }

    /** True once, when the picture should be given up on. */
    fun missing(nowMs: Long): Boolean {
        if (given || shown) return false
        val missing = when (video) {
            Video.NONE -> false
            Video.DROPPED -> true
            Video.CHOSEN -> playedMs + (playingSince?.let { nowMs - it } ?: 0L) >= limitMs
        }
        if (missing) given = true
        return missing
    }

    /** How long until [missing] could next be true, while playing; null when it can't be. */
    fun dueInMs(nowMs: Long): Long? {
        if (given || shown || video != Video.CHOSEN || playingSince == null) return null
        return (limitMs - playedMs - (nowMs - playingSince!!)).coerceAtLeast(0L)
    }

    companion object {
        /** A slow 4K start shows its first frame well within this once the sound is playing. */
        const val LIMIT_MS = 6_000L

        /** What [tracks] means, from whether the stream has a picture and whether one of its tracks was chosen. */
        fun video(hasPicture: Boolean, chosen: Boolean): Video = when {
            !hasPicture -> Video.NONE
            chosen -> Video.CHOSEN
            else -> Video.DROPPED
        }
    }
}
