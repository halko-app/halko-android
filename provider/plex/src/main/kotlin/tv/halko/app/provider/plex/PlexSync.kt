// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.SyncIdentity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Watch-sync support for one Plex server. Plex's watched state belongs to the token's
 * user, so every read here is already scoped to the right account (shared users too).
 */
internal class PlexSync(
    private val source: SourceId,
    private val fetch: suspend (path: String, params: Map<String, String>) -> PlexContainer,
    private val sections: suspend () -> List<PlexDirectory>,
) {
    /** Show ids by show ratingKey: episodes are identified by their show's ids. */
    private val showIds = ConcurrentHashMap<String, ExternalIds>()

    private val indexLock = Mutex()
    private var index: Index? = null

    private class Index(
        val builtAt: Long,
        val movies: Map<String, String>,
        val shows: Map<String, String>,
        val episodes: ConcurrentHashMap<String, Map<Pair<Int, Int>, String>> = ConcurrentHashMap(),
    )

    suspend fun identity(ratingKey: String): SyncIdentity? {
        val m = fetch("/library/metadata/$ratingKey", mapOf("includeGuids" to "1")).metadata.firstOrNull() ?: return null
        return identityOf(m)
    }

    private suspend fun identityOf(m: PlexMetadata): SyncIdentity? = when (m.type) {
        "movie" -> SyncIdentity(MediaType.MOVIE, PlexMapper.externalIds(m.guids.map { it.id }))
        "episode" -> {
            val show = m.grandparentRatingKey?.let { showIdsFor(it) } ?: ExternalIds()
            SyncIdentity(MediaType.EPISODE, show, m.parentIndex, m.index)
        }
        else -> null
    }

    private suspend fun showIdsFor(showKey: String): ExternalIds = showIds[showKey] ?: run {
        val show = fetch("/library/metadata/$showKey", mapOf("includeGuids" to "1")).metadata.firstOrNull()
        PlexMapper.externalIds(show?.guids?.map { it.id }.orEmpty()).also { showIds[showKey] = it }
    }

    /** Movies and episodes finished since [sinceEpochMs], using Plex's lastViewedAt filter. */
    suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> {
        val since = (sinceEpochMs / 1000).toString()
        val plays = ArrayList<LocalPlay>()
        for (section in sections()) {
            val type = when (section.type) {
                "movie" -> TYPE_MOVIE
                "show" -> TYPE_EPISODE
                else -> continue
            }
            forEachPage(fetch, "/library/sections/${section.key}/all", mapOf("type" to type, "includeGuids" to "1", "lastViewedAt>>" to since)) { items ->
                for (m in items) {
                    if ((m.viewCount ?: 0) <= 0) continue
                    val identity = identityOf(m)?.takeIf { it.isUsable } ?: continue
                    val at = m.lastViewedAt?.times(1000) ?: continue
                    plays += LocalPlay(MediaRef(source, m.ratingKey), identity, at)
                }
            }
        }
        return plays
    }

    suspend fun findLocal(identity: SyncIdentity): MediaRef? {
        val idx = index()
        return when (identity.type) {
            MediaType.MOVIE -> keysOf(identity.ids).firstNotNullOfOrNull { idx.movies[it] }?.let { MediaRef(source, it) }
            MediaType.SHOW -> keysOf(identity.ids).firstNotNullOfOrNull { idx.shows[it] }?.let { MediaRef(source, it) }
            MediaType.EPISODE -> {
                val show = keysOf(identity.ids).firstNotNullOfOrNull { idx.shows[it] } ?: return null
                val season = identity.season ?: return null
                val episode = identity.episode ?: return null
                val leaves = idx.episodes[show] ?: fetch("/library/metadata/$show/allLeaves", emptyMap()).metadata
                    .mapNotNull { e -> if (e.parentIndex != null && e.index != null) (e.parentIndex to e.index) to e.ratingKey else null }
                    .toMap()
                    .also { idx.episodes[show] = it }
                leaves[season to episode]?.let { MediaRef(source, it) }
            }
            else -> null
        }
    }

    /** id → ratingKey for every movie and show; rebuilt at most hourly. */
    private suspend fun index(): Index = indexLock.withLock {
        index?.takeIf { System.currentTimeMillis() - it.builtAt < INDEX_TTL_MS }?.let { return@withLock it }
        val movies = HashMap<String, String>()
        val shows = HashMap<String, String>()
        for (section in sections()) {
            val (type, target) = when (section.type) {
                "movie" -> TYPE_MOVIE to movies
                "show" -> TYPE_SHOW to shows
                else -> continue
            }
            forEachPage(fetch, "/library/sections/${section.key}/all", mapOf("type" to type, "includeGuids" to "1")) { items ->
                items.forEach { m ->
                    keysOf(PlexMapper.externalIds(m.guids.map { it.id })).forEach { key -> target.putIfAbsent(key, m.ratingKey) }
                    if (type == TYPE_SHOW) showIds.putIfAbsent(m.ratingKey, PlexMapper.externalIds(m.guids.map { it.id }))
                }
            }
        }
        Index(System.currentTimeMillis(), movies, shows).also { index = it }
    }

    companion object {
        private const val TYPE_MOVIE = "1"
        private const val TYPE_SHOW = "2"
        private const val TYPE_EPISODE = "4"
        private const val INDEX_TTL_MS = 60 * 60 * 1000L

        /** Titles per request. A whole library in one reply can be over 100 MB for a big server, more than a TV's heap. */
        internal const val PAGE_SIZE = 500

        /**
         * Reads [path] a page at a time and hands each page to [onPage], so only one page is in memory at once.
         * Stops at the server's total, or at the first short or empty page when it gives no total.
         */
        internal suspend fun forEachPage(
            fetch: suspend (path: String, params: Map<String, String>) -> PlexContainer,
            path: String,
            params: Map<String, String>,
            pageSize: Int = PAGE_SIZE,
            onPage: suspend (List<PlexMetadata>) -> Unit,
        ) {
            var offset = 0
            while (true) {
                val page = fetch(
                    path,
                    params + mapOf("X-Plex-Container-Start" to offset.toString(), "X-Plex-Container-Size" to pageSize.toString()),
                )
                if (page.metadata.isEmpty()) return
                onPage(page.metadata)
                offset += page.metadata.size
                val total = page.totalSize
                if (if (total != null) offset >= total else page.metadata.size < pageSize) return
            }
        }

        fun keysOf(ids: ExternalIds): List<String> = listOfNotNull(
            ids.imdb?.let { "imdb:$it" },
            ids.tmdb?.let { "tmdb:$it" },
            ids.tvdb?.let { "tvdb:$it" },
        )
    }
}
