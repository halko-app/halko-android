// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.MediaItem

/**
 * How long a title stays on Continue watching without being watched (Settings › Appearance; off by default). Only the
 * row changes: the progress stays on the servers, and the title comes back as soon as it is watched again.
 */
object ContinueAge {
    /** The choices in days, off (0) first. */
    val CHOICES = listOf(0, 14, 30, 90, 180, 365)

    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /**
     * Whether a Continue watching entry stays, given its [copies] on each server: the newest last-watched time among
     * them must be within [days]. An entry with a copy that has no time stays, so nothing leaves the row by mistake.
     */
    fun keeps(copies: List<MediaItem>, days: Int, nowMs: Long): Boolean {
        if (days <= 0) return true
        // A copy with no time may be a next episode its server kept for being recent: an older copy can't outvote it.
        if (copies.any { it.watchState.lastWatchedAtEpochMs == null }) return true
        val newest = copies.mapNotNull { it.watchState.lastWatchedAtEpochMs }.maxOrNull() ?: return true
        return nowMs - newest <= days * DAY_MS
    }

    /** The time a title must have been watched since to stay, for a server that can filter by it; null when off. */
    fun since(days: Int, nowMs: Long): Long? = if (days <= 0) null else nowMs - days * DAY_MS

    fun label(days: Int): String = when (days) {
        0 -> "Never"
        14 -> "After 2 weeks"
        180 -> "After 6 months"
        365 -> "After a year"
        else -> "After $days days"
    }

    /** The next choice for a tap that steps through them; an unknown value goes to the first limit. */
    fun next(days: Int): Int {
        val at = CHOICES.indexOf(days)
        if (at < 0) return CHOICES[1]
        return CHOICES[(at + 1) % CHOICES.size]
    }
}
