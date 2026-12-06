// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.CatalogManager
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.discover.TmdbAiring
import tv.halko.app.provider.MediaSource.Capability
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * The calendar across servers: Silo, Jellyfin and Emby keep their own; for the rest (Plex), the shows watched lately
 * are looked up on TMDB for their last and next episode. The same episode on several servers is listed once.
 */
class CalendarRepository(
    private val registry: SourceRegistry,
    private val catalog: CatalogManager,
    private val discover: DiscoverRepository,
) {
    private data class Cached(val at: Long, val airings: List<TmdbAiring>)

    private val tmdbCache = ConcurrentHashMap<Long, Cached>()

    /** Entries from [only] (every server when null), one per episode or film. */
    suspend fun entries(
        start: LocalDate,
        end: LocalDate,
        only: Set<SourceId>? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<CalendarEntry> =
        coroutineScope {
            val sources = registry.sources.value.filter { only == null || it.id in only }
            val native = sources.filter { Capability.CALENDAR in it.capabilities }.map { s ->
                async { attempt { s.calendar(start.toString(), end.toString(), zone.id) }.orEmpty() }
            }
            val others = sources.filter { Capability.CALENDAR !in it.capabilities }.map { it.id }.toSet()
            val looked = async { if (others.isEmpty()) emptyList() else fromTmdb(others, start, end) }
            merge(native.awaitAll().flatten() + looked.await())
        }

    /** Recently watched shows on [sources], their TMDB airings that fall in the window. */
    private suspend fun fromTmdb(sources: Set<SourceId>, start: LocalDate, end: LocalDate): List<CalendarEntry> = coroutineScope {
        val since = System.currentTimeMillis() - RECENT_MS
        val shows = catalog.merged(MediaType.SHOW, "calendar")
            .mapNotNull { m -> m.copies.firstOrNull { it.ref.source in sources && it.externalIds.tmdb != null } }
            .filter { (it.watchState.lastWatchedAtEpochMs ?: 0) > since }
            .sortedByDescending { it.watchState.lastWatchedAtEpochMs }
            .take(MAX_SHOWS)
            .let { catalog.hydrate(it) }
        val gate = Semaphore(PARALLEL)
        shows.map { show ->
            async {
                gate.withPermit { airings(show.externalIds.tmdb!!) }.mapNotNull { a ->
                    val day = runCatching { LocalDate.parse(a.airDate) }.getOrNull() ?: return@mapNotNull null
                    if (day < start || day > end) return@mapNotNull null
                    // The server has no entry for the episode, so the card is the show's (its page and hold-OK
                    // menu act on the show), labelled with the episode.
                    CalendarEntry(
                        item = show.copy(seasonNumber = a.season, episodeNumber = a.episode),
                        day = a.airDate,
                        badges = if (a.episode == 1) setOf(if (a.season == 1) CalendarBadge.SERIES_PREMIERE else CalendarBadge.SEASON_PREMIERE) else emptySet(),
                    )
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun airings(tmdbId: Long): List<TmdbAiring> {
        val now = System.currentTimeMillis()
        tmdbCache[tmdbId]?.takeIf { now - it.at < CACHE_MS }?.let { return it.airings }
        val fresh = attempt { discover.airings(tmdbId) } ?: return tmdbCache[tmdbId]?.airings.orEmpty()
        tmdbCache[tmdbId] = Cached(now, fresh)
        return fresh
    }

    companion object {
        private const val RECENT_MS = 180L * 24 * 60 * 60 * 1000
        private const val MAX_SHOWS = 40
        private const val PARALLEL = 6
        private const val CACHE_MS = 6L * 60 * 60 * 1000

        /** One entry per episode or film, preferring one with a time; ordered by day, time, then show. */
        fun merge(entries: List<CalendarEntry>): List<CalendarEntry> =
            entries.sortedByDescending { it.airAtEpochMs != null }
                .distinctBy { e ->
                    val i = e.item
                    if (i.type != MediaType.MOVIE) "e|${(i.showTitle ?: i.title).lowercase()}|${i.seasonNumber}|${i.episodeNumber}"
                    else "m|${i.title.lowercase()}|${e.day}"
                }
                .sortedWith(compareBy({ it.day }, { it.airAtEpochMs ?: Long.MAX_VALUE }, { (it.item.showTitle ?: it.item.title).lowercase() }, { it.item.seasonNumber }, { it.item.episodeNumber }))
    }
}
