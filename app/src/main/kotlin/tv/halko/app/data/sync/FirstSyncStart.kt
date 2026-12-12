// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.serialization.Serializable

/** Where a service's first sync looks back from, worked out when it was first tried. */
@Serializable
internal data class FirstStart(val from: Long, val savedAt: Long, val lookbackDays: Int)

/**
 * A first sync keeps its starting point until it succeeds. Worked out again at each attempt, the look-back would move on
 * with the clock, and a retry would start after plays the failed attempt had read, which are then never sent.
 */
internal object FirstSyncStart {
    /** A starting point older than this is worked out again: the service was more likely reconnected than retried. */
    const val KEPT_MS = 7L * 24 * 60 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L

    /** The starting point for [id]: the saved one when it is recent and for the same look-back, otherwise a new one. */
    fun startFor(saved: Map<String, FirstStart>, id: String, now: Long, lookbackDays: Int): FirstStart =
        saved[id]?.takeIf { it.lookbackDays == lookbackDays && now - it.savedAt in 0 until KEPT_MS }
            ?: FirstStart(if (lookbackDays == 0) 0L else now - lookbackDays * DAY_MS, now, lookbackDays)
}
