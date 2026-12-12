// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.PlaybackException

/** Whether a playback error means the server couldn't be reached, rather than that this way of playing failed. */
object ConnectionLoss {
    fun lost(errorCode: Int, httpStatus: Int?): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> true
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpStatus != null && (httpStatus == 408 || httpStatus == 429 || httpStatus >= 500)
        else -> false
    }
}

/** The waits between attempts to reconnect: one second doubling to fifteen, about two minutes in all. */
class Backoff {
    private var next = FIRST_MS
    private var spent = 0L

    /** The next wait, or null when it is time to give up. */
    fun next(): Long? {
        if (spent >= BUDGET_MS) return null
        val wait = next
        spent += wait
        next = (next * 2).coerceAtMost(CAP_MS)
        return wait
    }

    /**
     * The wait before the next try when the server asked for [askedMs]: it stands in for the next step, never shorter
     * than that step nor longer than what is left of the budget, and all of it counts. Null when it is time to give up.
     */
    fun serverAsked(askedMs: Long): Long? {
        val before = spent
        val step = next() ?: return null
        val wait = maxOf(askedMs, step).coerceAtMost(BUDGET_MS - before)
        spent = before + wait
        return wait
    }

    fun reset() {
        next = FIRST_MS
        spent = 0
    }

    private companion object {
        const val FIRST_MS = 1_000L
        const val CAP_MS = 15_000L
        const val BUDGET_MS = 120_000L
    }
}
