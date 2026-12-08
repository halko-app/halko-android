// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * When a library whose read again failed is tried again: [first] after the first failure, twice as long after each
 * one after that, never longer than [longest]. Kept in memory only, so a new start tries at once. Not thread-safe:
 * used under the catalogue's lock.
 */
class ReadRetry(private val first: Long, private val longest: Long) {
    private val waits = HashMap<String, Pair<Int, Long>>()

    /** Whether [library] (a library key) may be read again at [now]. */
    fun due(library: String, now: Long): Boolean = waits[library]?.let { (_, at) -> now >= at } ?: true

    /** Notes how [library]'s read at [now] went: a success forgets earlier failures. */
    fun after(library: String, succeeded: Boolean, now: Long) {
        if (succeeded) {
            waits.remove(library)
            return
        }
        val failures = (waits[library]?.first ?: 0) + 1
        val wait = (first shl (failures - 1).coerceAtMost(SHIFT_CAP)).coerceAtMost(longest)
        waits[library] = failures to now + wait
    }

    private companion object {
        /** Enough doublings to pass any sensible [longest] without overflowing. */
        const val SHIFT_CAP = 20
    }
}
