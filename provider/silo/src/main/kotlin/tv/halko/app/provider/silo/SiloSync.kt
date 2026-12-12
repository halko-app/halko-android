// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SyncIdentity

/**
 * Small saved state for a Silo source: the episodes each series had played when a reader last read it. [key] names the
 * source, the Silo profile it reads as (the profile can be switched later) and the reader.
 */
interface SiloHistoryStore {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
}

@Serializable
internal data class EpisodeNumber(val season: Int, val episode: Int)

/**
 * A series' played episodes as one read found them. [since] is the read's own starting point: a reader's next sync starts
 * later only once that read's plays were sent, so the newest snapshot from an earlier starting point is what was sent.
 */
@Serializable
internal data class SeriesSnapshot(val series: String, val since: Long, val played: Set<EpisodeNumber>) {
    // With nothing sent before, there is no way to date earlier episodes.
    fun additions(sent: SeriesSnapshot?): Set<EpisodeNumber> =
        if (sent == null) emptySet() else played - sent.played

    companion object {
        /** What [series] had when its plays were last sent, for a read starting at [since]. */
        fun sent(stored: List<SeriesSnapshot>, series: String, since: Long): SeriesSnapshot? =
            stored.filter { it.series == series && it.since < since }.maxByOrNull { it.since }

        /**
         * [stored] with [made] in, a retry's replacing the one it retries; two per series, and [limit] series at most beyond
         * those just read, which are always kept (newest first).
         */
        fun keep(stored: List<SeriesSnapshot>, made: List<SeriesSnapshot>, limit: Int): List<SeriesSnapshot> =
            (stored.filter { old -> made.none { it.series == old.series && it.since == old.since } } + made)
                .groupBy { it.series }.values
                .map { it.sortedByDescending(SeriesSnapshot::since).take(2) }
                .sortedByDescending { it.first().since }
                .take(maxOf(limit, made.distinctBy { it.series }.size))
                .flatten()
    }
}

/** The most recent watch behind a history card (GET /api/v2/history). */
@Serializable
internal data class HistoryWatch(val mediaItemId: String, val watchedAt: String = "", val completed: Boolean = false)

/** A history card: the catalog card (a series stands in for its episodes) plus the watch. */
@Serializable
internal data class HistoryCard(
    val contentId: String,
    val type: String,
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val watch: HistoryWatch,
)

@Serializable
internal data class HistoryPage(val items: List<HistoryCard> = emptyList(), val page: PageInfo? = null)

/**
 * Silo's side of watch sync (MDBList). History gives what was finished since the last sync. Silo has no lookup by
 * IMDb / TMDB / TVDB id, so finding a title goes through Halko's catalogue of this server's libraries.
 */
internal class SiloSync(
    private val source: SourceId,
    private val http: SiloHttp,
    private val host: HostContext,
    private val item: suspend (MediaRef) -> MediaItem,
    private val children: suspend (MediaRef) -> List<MediaItem>,
    private val history: SiloHistoryStore? = null,
    private val historyKey: String = source.value,
) {
    suspend fun watchedSince(sinceEpochMs: Long, reader: String = ""): List<LocalPlay> {
        val plays = ArrayList<LocalPlay>()
        val key = "$historyKey/$reader"
        // Snapshots that can't be read start again: series then send only their card's episode, as on a first run.
        val stored = try {
            history?.read(key)?.let { SiloJson.decodeFromString<List<SeriesSnapshot>>(it) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val made = ArrayList<SeriesSnapshot>()
        val listed = HashSet<String>()
        var added = 0
        var cursor: String? = null
        val seen = HashSet<String>()
        // To the last sync however far back that is: stopping early would leave plays that are never sent.
        while (true) {
            val params = buildMap {
                put("limit", PAGE_SIZE.toString())
                cursor?.let { put("cursor", it) }
            }
            val page = http.get("/api/v2/history", params, HistoryPage.serializer())
            var older = false
            for (card in page.items) {
                val at = SiloMapper.parseInstant(card.watch.watchedAt) ?: continue
                // History is newest first: once past the last sync, the rest is older still.
                if (at < sinceEpochMs) { older = true; break }
                // A card for an episode still being watched can have finished ones behind it, so the series is still read.
                val own = if (card.watch.completed) play(card, at) else null
                if (own != null) plays.add(own)
                if (history == null || card.type != "series" || !listed.add(card.contentId)) continue
                val ids = SiloMapper.externalIds(card.imdbId, card.tmdbId, card.tvdbId)
                // Episodes that couldn't be sent aren't recorded as sent: they go once the series can be named.
                if (!SyncIdentity(MediaType.EPISODE, ids, 1, 1).isUsable) continue
                val sent = SeriesSnapshot.sent(stored, card.contentId, sinceEpochMs)
                // Newest first, so a first sync of a long history lists only the series that can be kept.
                if (sent == null && added++ >= SERIES_LIMIT) continue

                val played = try {
                    playedEpisodes(card.contentId)
                } catch (e: SiloHttpException) {
                    // A series the server no longer has is passed over, as a deleted episode is.
                    if (e.code == 404) continue else throw e
                }
                // An empty answer says nothing: taken as true, every episode would go out as new at the next sync.
                if (played.isEmpty()) continue
                val current = SeriesSnapshot(card.contentId, sinceEpochMs, played.keys)
                // What was sent stays sent: an episode missing from one answer (a season that didn't list) isn't new later.
                made += current.copy(played = current.played + sent?.played.orEmpty())
                // Silo dates only the latest watch, so the other episodes share its time.
                for (number in current.additions(sent)) {
                    val identity = SyncIdentity(MediaType.EPISODE, ids, number.season, number.episode)
                    val ref = played.getValue(number)
                    if (identity.isUsable && identity != own?.identity && ref != own?.ref) {
                        plays.add(LocalPlay(ref, identity, at))
                    }
                }
            }
            if (older || page.page?.hasMore != true) break
            // More to read but no way on: fail the read, so the sync doesn't move past plays it never saw.
            cursor = page.page.nextCursor?.takeIf(seen::add)
                ?: throw ProviderException("Silo's watch history stopped part way through, so this sync didn't finish.")
        }
        // A later page or listing can still fail: nothing is saved until the whole read succeeds. Saved, it still counts as
        // sent only when the reader's next sync starts later, so a send that fails after this is read again in full.
        if (made.isNotEmpty()) history?.write(key, SiloJson.encodeToString(SeriesSnapshot.keep(stored, made, SERIES_LIMIT)))
        return plays
    }

    private suspend fun playedEpisodes(series: String): Map<EpisodeNumber, MediaRef> {
        val played = mutableMapOf<EpisodeNumber, MediaRef>()
        for (season in children(MediaRef(source, series))) {
            // A season the server no longer has is passed over; the rest of the series still counts.
            val episodes = try {
                children(season.ref)
            } catch (e: SiloHttpException) {
                if (e.code == 404) continue else throw e
            }
            for (episode in episodes) {
                if (!episode.watchState.watched) continue
                val number = EpisodeNumber(episode.seasonNumber ?: continue, episode.episodeNumber ?: continue)
                played[number] = episode.ref
            }
        }
        return played
    }

    private suspend fun play(card: HistoryCard, at: Long): LocalPlay? {
        val ids = SiloMapper.externalIds(card.imdbId, card.tmdbId, card.tvdbId)
        val identity = when (card.type) {
            "movie" -> SyncIdentity(MediaType.MOVIE, ids)
            // An episode watch comes as its series card; the episode's numbers come from the episode itself.
            "series" -> {
                // Only an episode the server no longer has is skipped. Any other failure fails the read, so the sync
                // doesn't move past a play it couldn't send.
                val episode = try {
                    item(MediaRef(source, card.watch.mediaItemId))
                } catch (e: SiloHttpException) {
                    if (e.code == 404) return null else throw e
                }
                SyncIdentity(MediaType.EPISODE, ids, episode.seasonNumber, episode.episodeNumber)
            }
            else -> return null
        }
        return LocalPlay(MediaRef(source, card.watch.mediaItemId), identity, at).takeIf { identity.isUsable }
    }

    suspend fun findLocal(identity: SyncIdentity): MediaRef? = when (identity.type) {
        MediaType.MOVIE, MediaType.SHOW -> host.findInCatalog(source, identity.type, identity.ids)
        MediaType.EPISODE -> {
            val show = host.findInCatalog(source, MediaType.SHOW, identity.ids)
            if (show == null || identity.season == null || identity.episode == null) {
                null
            } else {
                val season = numbered(show) { it.seasonNumber }[identity.season]
                season?.let { s -> numbered(s) { it.episodeNumber }[identity.episode] }
            }
        }
        else -> null
    }

    private class Numbered(val refs: Map<Int, MediaRef>, val readAt: Long)

    private val numbered = java.util.concurrent.ConcurrentHashMap<MediaRef, Numbered>()

    /**
     * A show's seasons or a season's episodes by number. A sync looks up many episodes of the same show in a row, so
     * the lists are kept for [NUMBERS_KEPT_MS] rather than read again for each one.
     */
    private suspend fun numbered(parent: MediaRef, number: (MediaItem) -> Int?): Map<Int, MediaRef> {
        val now = System.currentTimeMillis()
        numbered[parent]?.takeIf { now - it.readAt < NUMBERS_KEPT_MS }?.let { return it.refs }
        // Reversed so that, as before, the first child with a number is the one found.
        val refs = children(parent).reversed().mapNotNull { c -> number(c)?.let { it to c.ref } }.toMap()
        numbered.values.removeIf { now - it.readAt >= NUMBERS_KEPT_MS }
        numbered[parent] = Numbered(refs, now)
        return refs
    }

    /** What MDBList knows a title by: a film's or series' own ids, or an episode's series ids with its numbers. */
    suspend fun identity(ref: MediaRef): SyncIdentity? {
        val detail = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        return when (detail.type) {
            "movie" -> SyncIdentity(MediaType.MOVIE, SiloMapper.externalIds(detail.imdbId, detail.tmdbId, detail.tvdbId))
            "series" -> SyncIdentity(MediaType.SHOW, SiloMapper.externalIds(detail.imdbId, detail.tmdbId, detail.tvdbId))
            "episode" -> {
                val series = detail.seriesId ?: return null
                val show = http.get("/api/v2/catalog/items/$series", emptyMap(), CatalogItem.serializer())
                SyncIdentity(
                    MediaType.EPISODE,
                    SiloMapper.externalIds(show.imdbId, show.tmdbId, show.tvdbId),
                    detail.seasonNumber,
                    detail.episodeNumber,
                )
            }
            else -> null
        }?.takeIf { it.isUsable }
    }

    private companion object {
        const val SERIES_LIMIT = 300
        const val PAGE_SIZE = 100
        /** How long seasons and episodes are kept for sync lookups; one added since is found after this. */
        const val NUMBERS_KEPT_MS = 10 * 60_000L
    }
}
