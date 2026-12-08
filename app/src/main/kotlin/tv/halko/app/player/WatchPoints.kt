// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackSession

/** Where the server says the end credits start, on the title's timeline, if it says. */
fun PlaybackSession.creditsStartMs(): Long? = markers.firstOrNull { it.type == PlaybackMarker.Type.CREDITS }?.startMs

/**
 * When a play counts as finished and when it counts as started, one rule for every server and tracking service.
 *
 * Finished: at the end credits, when the server marks where they start and that is past [CREDITS_FROM] of the runtime;
 * otherwise at [FINISHED_AT]. A finished play is reported at its full runtime, so every server marks it watched.
 *
 * Started (worth a resume point): from [STARTED_AFTER_MS] or [STARTED_AT] of the runtime, whichever is later, and never
 * past the finished point. A play left before that is reported where it started, so a short look neither wipes an
 * earlier resume point nor leaves a new one.
 *
 * With no runtime known (live, or a server that gives none) nothing is changed.
 */
class WatchPoints(durationMs: Long?, creditsStartMs: Long?) {
    private val durationMs: Long? = durationMs?.takeIf { it > 0 }

    /** Where the title counts as watched, or null when the runtime isn't known. */
    val finishedAtMs: Long? = this.durationMs?.let { d ->
        creditsStartMs?.takeIf { it > d * CREDITS_FROM && it < d } ?: (d * FINISHED_AT).toLong()
    }

    /** Where a play starts to count as part-watched, or null when the runtime isn't known. */
    val startedAtMs: Long? = this.durationMs?.let { d ->
        maxOf(STARTED_AFTER_MS, (d * STARTED_AT).toLong()).coerceAtMost(finishedAtMs ?: d)
    }

    fun finished(positionMs: Long): Boolean = finishedAtMs?.let { positionMs >= it } ?: false

    fun started(positionMs: Long): Boolean = startedAtMs?.let { positionMs >= it } ?: true

    /** The position to send when the play stops. [startedFromMs] is where this viewing began. */
    fun stopPosition(positionMs: Long, startedFromMs: Long?): Long = when {
        durationMs == null -> positionMs
        finished(positionMs) -> durationMs
        else -> reportPosition(positionMs, startedFromMs)
    }

    /** The position to send while playing: the real one, except before the play has started to count. */
    fun reportPosition(positionMs: Long, startedFromMs: Long?): Long =
        if (started(positionMs)) positionMs else startedFromMs ?: 0L

    /**
     * Progress for the tracking services: 100 once finished, and otherwise kept under the point where they count a
     * play as watched, so they never decide sooner than the servers do.
     */
    fun scrobblePercent(positionMs: Long): Float {
        val d = durationMs ?: return 0f
        if (finished(positionMs)) return 100f
        return (positionMs * 100f / d).coerceIn(0f, SCROBBLE_CAP)
    }

    companion object {
        const val FINISHED_AT = 0.9
        const val CREDITS_FROM = 0.7
        const val STARTED_AT = 0.05
        const val STARTED_AFTER_MS = 120_000L
        /** The tracking services count a stop at 80 % or more as watched. */
        const val SCROBBLE_CAP = 79.9f

        /** True once a play has really run long enough to tell the tracking services it is being watched. */
        fun announce(playedMs: Long): Boolean = playedMs >= STARTED_AFTER_MS
    }
}
