// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

/**
 * The watchlist page's three parts: what a server has (ready to watch, newest added first), what isn't out yet
 * (soonest first), and what is out but on none of the servers (newest added first).
 */
data class WatchlistParts(
    val ready: List<WatchlistEntry>,
    val comingSoon: List<WatchlistEntry>,
    val elsewhere: List<WatchlistEntry>,
) {
    val isEmpty: Boolean get() = ready.isEmpty() && comingSoon.isEmpty() && elsewhere.isEmpty()

    companion object {
        /**
         * Splits [entries]: [onServer] says whether a server has a title; [today] is "2026-12-08". A title a server has is
         * ready whatever its date; one with a date after today is coming soon.
         */
        fun of(entries: List<WatchlistEntry>, today: String, onServer: (WatchlistEntry) -> Boolean): WatchlistParts {
            val ready = entries.filter(onServer)
            val rest = entries - ready.toSet()
            val (soon, out) = rest.partition { e -> e.released.let { it != null && it > today } }
            return WatchlistParts(
                ready = ready.sortedByDescending { it.addedAt },
                comingSoon = soon.sortedBy { it.released },
                elsewhere = out.sortedByDescending { it.addedAt },
            )
        }

        /**
         * The date that counts for a film: the first home release (digital or disc) where TMDB has one, otherwise the
         * first cinema release. Dates are "2027-05-14".
         */
        fun filmDate(cinema: List<String>, home: List<String>): String? = home.minOrNull() ?: cinema.minOrNull()
    }
}
