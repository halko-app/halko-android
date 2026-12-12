// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SyncIdentity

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
) {
    suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> {
        val plays = ArrayList<LocalPlay>()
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
                if (!card.watch.completed) continue
                play(card, at)?.let(plays::add)
            }
            if (older || page.page?.hasMore != true) break
            // More to read but no way on: fail the read, so the sync doesn't move past plays it never saw.
            cursor = page.page.nextCursor?.takeIf(seen::add)
                ?: throw ProviderException("Silo's watch history stopped part way through, so this sync didn't finish.")
        }
        return plays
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
        const val PAGE_SIZE = 100
        /** How long seasons and episodes are kept for sync lookups; one added since is found after this. */
        const val NUMBERS_KEPT_MS = 10 * 60_000L
    }
}
