// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * Notices when the playback position runs far ahead of the time actually spent playing, which a damaged stream can
 * cause: the player's clock leaps minutes forward without the viewer asking. The viewer's own seeks are not counted.
 *
 * Once the leaps add up to [flagMs], [jumped] is true and [trusted] takes them off the position, so the server keeps
 * the point the viewer really reached rather than marking the title watched, and the next episode doesn't start by
 * itself. Smaller leaps change nothing.
 */
class ClockJumps(private val slackMs: Long = 5_000, private val flagMs: Long = 30_000) {
    private var lastPositionMs: Long? = null
    private var lastAtMs = 0L
    private var leapedMs = 0L

    val jumped: Boolean get() = leapedMs >= flagMs

    /** The position and the time it was read at ([nowMs] from a clock that only moves forward). */
    fun sample(nowMs: Long, positionMs: Long, speed: Float) {
        lastPositionMs?.let { before ->
            val playable = ((nowMs - lastAtMs).coerceAtLeast(0) * speed.coerceAtLeast(1f)).toLong()
            val advance = positionMs - before
            if (advance > playable + slackMs) leapedMs += advance - playable
        }
        lastPositionMs = positionMs
        lastAtMs = nowMs
    }

    /** The viewer moved the position: start again from where it is now, leaps forgiven. */
    fun seeked() {
        lastPositionMs = null
        leapedMs = 0
    }

    /** The position moved for a reason that is not a leap (a new stream, a speed change): measure from the next sample. */
    fun rebase() {
        lastPositionMs = null
    }

    /** [positionMs] less the leaps, once there have been enough of them to count. */
    fun trusted(positionMs: Long): Long = if (jumped) (positionMs - leapedMs).coerceAtLeast(0) else positionMs
}
