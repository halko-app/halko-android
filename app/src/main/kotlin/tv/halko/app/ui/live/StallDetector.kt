// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

/**
 * Spots live streams that are stuck: buffering for too long, or "playing" with the position
 * frozen (a provider that keeps the connection open but stops sending video). Pure logic, fed
 * once a second by the player, so it can be tested without a device.
 */
class StallDetector(
    private val bufferingLimitMs: Long = 20_000,
    private val frozenLimitMs: Long = 10_000,
    /** Playback this long without a stall counts as recovered, resetting [restartsInARow]. */
    private val healthyAfterMs: Long = 30_000,
    val maxRestartsInARow: Int = 5,
    /** A channel that hasn't started in this long isn't going to: the viewer is told, rather than left with a spinner. */
    private val startLimitMs: Long = 40_000,
) {
    enum class State { IDLE, BUFFERING, READY, ENDED }
    enum class Verdict { OK, RESTART, GIVE_UP, NEVER_STARTED }

    private var bufferingSince: Long? = null
    private var lastPosition = -1L
    private var positionSince = 0L
    private var healthySince: Long? = null
    private var started = false
    private var startingSince: Long? = null
    var restartsInARow = 0
        private set

    fun check(nowMs: Long, playWhenReady: Boolean, state: State, isPlaying: Boolean, positionMs: Long): Verdict {
        if (state == State.READY) started = true
        // Reconnecting after an error counts as still starting; being paused doesn't.
        if (!playWhenReady) startingSince = null
        else if (!started && startingSince == null) startingSince = nowMs
        if (!playWhenReady || state == State.IDLE || state == State.ENDED) {
            bufferingSince = null
            lastPosition = -1
            return Verdict.OK
        }
        val starting = startingSince
        if (!started && state == State.BUFFERING && starting != null && nowMs - starting >= startLimitMs) return Verdict.NEVER_STARTED
        val stalled = when (state) {
            State.BUFFERING -> {
                val since = bufferingSince ?: nowMs.also { bufferingSince = it }
                nowMs - since >= bufferingLimitMs
            }
            else -> {
                bufferingSince = null
                if (positionMs != lastPosition) {
                    lastPosition = positionMs
                    positionSince = nowMs
                }
                isPlaying && nowMs - positionSince >= frozenLimitMs
            }
        }
        if (!stalled) {
            if (state == State.READY && isPlaying) {
                val since = healthySince ?: nowMs.also { healthySince = it }
                if (nowMs - since >= healthyAfterMs) restartsInARow = 0
            } else {
                healthySince = null
            }
            return Verdict.OK
        }
        healthySince = null
        if (restartsInARow >= maxRestartsInARow) return Verdict.GIVE_UP
        restartsInARow++
        reset()
        return Verdict.RESTART
    }

    /** After a (re)start: clear timers but keep the restart count. */
    fun reset() {
        bufferingSince = null
        lastPosition = -1
        healthySince = null
    }

    /** A new channel: start completely fresh. */
    fun newStream() {
        reset()
        restartsInARow = 0
        started = false
        startingSince = null
    }
}
