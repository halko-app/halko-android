// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * The countdown to the next episode during the credits. It runs only while the credits play: a pause, or leaving the
 * credits, starts it again from the top.
 */
class UpNextCountdown(private val seconds: Long) {
    private var startedAt: Long? = null

    /** Seconds left, or null when no countdown runs; 0 means the next episode starts now. */
    fun tick(nowMs: Long, inCredits: Boolean, autoPlay: Boolean, playing: Boolean): Int? {
        if (!inCredits || !autoPlay || !playing) {
            startedAt = null
            return null
        }
        val started = startedAt ?: nowMs.also { startedAt = it }
        return (seconds - (nowMs - started) / 1000).toInt().coerceAtLeast(0)
    }
}

/** How long the up-next countdown runs before the next episode starts by itself. */
internal const val UP_NEXT_SECONDS = 10L
