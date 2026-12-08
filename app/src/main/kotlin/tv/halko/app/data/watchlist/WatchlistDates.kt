// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.provider.runCatchingCancellable

/**
 * Fills in watchlist titles' names, pictures and release dates from TMDB, and checks dates that may have moved. Used by
 * the watchlist page and by the check for titles that came out ([WatchlistNotes]).
 */
class WatchlistDates(private val repository: DiscoverRepository) {
    /**
     * Looks up [profileId]'s titles that are [due], at most [limit] of them. Only those details are written, onto the
     * list as it is when the lookups end, so a sync meanwhile isn't undone.
     */
    suspend fun refresh(watchlist: Watchlist, profileId: String, now: Long, today: String, limit: Int) {
        val stale = watchlist.read(profileId).entries.filter { due(it, now, today) }.take(limit)
        if (stale.isEmpty()) return
        val updated = coroutineScope {
            stale.chunked(PARALLEL).flatMap { chunk -> chunk.map { e -> async { lookUp(e, now) } }.awaitAll() }
        }.filterNotNull()
        if (updated.isEmpty()) return
        watchlist.change(profileId) { data -> withDetails(data, updated) }
    }

    private suspend fun lookUp(e: WatchlistEntry, now: Long): WatchlistEntry? {
        val tmdb = e.tmdb ?: return null
        val detail = if (e.title == null || e.poster == null) runCatchingCancellable { repository.detail(e.type, tmdb) }.getOrNull()?.title else null
        val date = runCatchingCancellable { repository.releaseDate(e.type, tmdb) }.getOrNull() ?: detail?.released ?: e.released
        if (detail == null && date == null) return null
        return e.copy(
            title = e.title ?: detail?.title,
            year = e.year ?: detail?.year,
            poster = e.poster ?: detail?.poster,
            released = date,
            checkedAt = now,
        )
    }

    companion object {
        private const val PARALLEL = 6
        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /**
         * Whether an entry needs TMDB: it has no name or picture yet, its date was never looked up, or it isn't out and
         * its date is a week old (dates move), or a day old when it is due within a week (so a note isn't late). Titles
         * already out are left alone.
         */
        fun due(e: WatchlistEntry, now: Long, today: String): Boolean {
            if (e.tmdb == null) return false
            if (e.title == null || e.poster == null || e.checkedAt == 0L) return true
            val out = e.released != null && e.released <= today
            if (out) return false
            val soon = e.released != null && runCatching {
                java.time.LocalDate.parse(e.released) <= java.time.LocalDate.parse(today).plusDays(7)
            }.getOrDefault(false)
            return now - e.checkedAt > if (soon) DAY_MS else WEEK_MS
        }

        /** [data] with each looked-up entry's name, year, picture and date copied onto the entry it matches. */
        fun withDetails(data: WatchlistData, looked: List<WatchlistEntry>): WatchlistData =
            data.copy(
                entries = data.entries.map { e ->
                    looked.firstOrNull { it.sameAs(e.type, e.ids) }?.let { l ->
                        e.copy(title = l.title, year = l.year, poster = l.poster, released = l.released, checkedAt = l.checkedAt)
                    } ?: e
                },
            )
    }
}
