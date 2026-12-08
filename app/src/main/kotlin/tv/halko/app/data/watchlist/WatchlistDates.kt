// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.provider.runCatchingCancellable

/**
 * Fills in watchlist titles' names, pictures and release dates from TMDB, and checks dates that may have moved. Used by
 * the watchlist page and by the check for titles that came out ([WatchlistNotes]).
 */
class WatchlistDates(private val repository: DiscoverRepository) {
    /**
     * Looks up [profileId]'s titles that are [due], at most [limit] of them ([pick]). Only those details are written, onto
     * the list as it is when the lookups end, so a sync meanwhile isn't undone. A title TMDB has nothing for is written
     * too, with the time, so it is tried again only after a day.
     */
    suspend fun refresh(watchlist: Watchlist, profileId: String, now: Long, today: String, limit: Int) {
        val stale = pick(watchlist.read(profileId).entries, now, today, limit)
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
        val date = runCatchingCancellable { repository.releaseDate(e.type, tmdb) }.getOrNull()
        return settled(e, detail, date, now)
    }

    companion object {
        private const val PARALLEL = 6
        private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /**
         * Whether an entry needs TMDB: it was never looked up, it still has no name or picture (tried again after a day, so
         * a title TMDB can't fill in doesn't use a lookup at every check), or it isn't out and its date is a week old
         * (dates move), or a day old when it is due within a week (so a note isn't late). Titles already out are left
         * alone.
         */
        fun due(e: WatchlistEntry, now: Long, today: String): Boolean {
            if (e.tmdb == null) return false
            if (e.checkedAt == 0L) return true
            if (e.title == null || e.poster == null) return now - e.checkedAt > DAY_MS
            val out = e.released != null && e.released <= today
            if (out) return false
            val soon = e.released != null && runCatching {
                java.time.LocalDate.parse(e.released) <= java.time.LocalDate.parse(today).plusDays(7)
            }.getOrDefault(false)
            return now - e.checkedAt > if (soon) DAY_MS else WEEK_MS
        }

        /**
         * Up to [limit] of the [entries] that are [due]. Missing names and pictures and date checks share the lookups:
         * at least half go to dates (when that many are due), so titles TMDB can't fill in never crowd the dates out.
         * Within each kind the longest-waiting come first, so none is passed over for ever.
         */
        fun pick(entries: List<WatchlistEntry>, now: Long, today: String, limit: Int): List<WatchlistEntry> {
            if (limit <= 0) return emptyList()
            val (missing, dates) = entries.filter { due(it, now, today) }.sortedBy { it.checkedAt }
                .partition { it.title == null || it.poster == null }
            val reserved = minOf(dates.size, maxOf(1, limit / 2))
            val details = missing.take(limit - reserved)
            return details + dates.take(limit - details.size)
        }

        /**
         * [e] after a lookup that found [detail] and [looked] (TMDB's date): what was missing filled in, the date
         * and the time. A lookup that found nothing still returns [e] with the time, so it is remembered.
         */
        fun settled(e: WatchlistEntry, detail: DiscoverTitle?, looked: String?, now: Long): WatchlistEntry {
            val date = looked ?: detail?.released ?: e.released
            if (detail == null && date == null) return e.copy(checkedAt = now)
            return e.copy(
                title = e.title ?: detail?.title,
                year = e.year ?: detail?.year,
                poster = e.poster ?: detail?.poster,
                released = date,
                checkedAt = now,
            )
        }

        /**
         * [data] with each looked-up entry's name, year, picture, date and time copied onto the entry it matches. A
         * lookup that found nothing for a field leaves what the entry has now.
         */
        fun withDetails(data: WatchlistData, looked: List<WatchlistEntry>): WatchlistData =
            data.copy(
                entries = data.entries.map { e ->
                    looked.firstOrNull { it.sameAs(e.type, e.ids) }?.let { l ->
                        e.copy(
                            title = l.title ?: e.title,
                            year = l.year ?: e.year,
                            poster = l.poster ?: e.poster,
                            released = l.released ?: e.released,
                            checkedAt = l.checkedAt,
                        )
                    } ?: e
                },
            )
    }
}
