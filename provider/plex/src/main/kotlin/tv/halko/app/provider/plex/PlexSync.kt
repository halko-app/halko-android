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
    /**
     * Halko's own catalogue of this server's libraries, searched by id (the host's `findInCatalog`). Plex has no
     * lookup by id of its own, and reading every title from the server to build one is over 100 MB on a big
     * library, so the titles Halko already holds are used. Null when a title isn't catalogued yet.
     */
    private val catalog: suspend (MediaType, ExternalIds) -> MediaRef?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Show ids by show ratingKey: episodes are identified by their show's ids. */
    private val showIds = ConcurrentHashMap<String, ExternalIds>()

    /** A show's season and episode numbers to ratingKey, and when they were read. */
    private class Leaves(val byNumber: Map<Pair<Int, Int>, String>, val readAt: Long)

    /** By show ratingKey. Read when first needed, and again (at most every [EPISODES_REREAD_MS]) when an episode isn't in it. */
    private val episodes = ConcurrentHashMap<String, Leaves>()
    private val episodesLock = Mutex()

    suspend fun identity(ratingKey: String): SyncIdentity? {
        val m = fetch("/library/metadata/$ratingKey", mapOf("includeGuids" to "1")).metadata.firstOrNull() ?: return null
        return identityOf(m)
    }

    private suspend fun identityOf(m: PlexMetadata): SyncIdentity? = when (m.type) {
        "movie" -> SyncIdentity(MediaType.MOVIE, PlexMapper.externalIds(m.guids.map { it.id }))
        "show" -> SyncIdentity(MediaType.SHOW, PlexMapper.externalIds(m.guids.map { it.id }))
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

    suspend fun findLocal(identity: SyncIdentity): MediaRef? = when (identity.type) {
        MediaType.MOVIE, MediaType.SHOW -> catalog(identity.type, identity.ids)
        MediaType.EPISODE -> {
            val show = catalog(MediaType.SHOW, identity.ids)?.itemId
            val season = identity.season
            val episode = identity.episode
            if (show == null || season == null || episode == null) {
                null
            } else {
                episodeKey(show, season, episode)?.let { MediaRef(source, it) }
            }
        }
        else -> null
    }

    /**
     * The episode's ratingKey from the show's cached list. An episode added since the list was read is looked for by
     * reading the list again, but not more than once in [EPISODES_REREAD_MS], so a number that doesn't exist costs nothing.
     */
    private suspend fun episodeKey(show: String, season: Int, episode: Int): String? {
        episodes[show]?.byNumber?.get(season to episode)?.let { return it }
        return episodesLock.withLock {
            val cached = episodes[show]
            cached?.byNumber?.get(season to episode)?.let { return@withLock it }
            if (cached != null && now() - cached.readAt < EPISODES_REREAD_MS) return@withLock null
            val read = fetch("/library/metadata/$show/allLeaves", emptyMap()).metadata
                .mapNotNull { e -> if (e.parentIndex != null && e.index != null) (e.parentIndex to e.index) to e.ratingKey else null }
                .toMap()
            Leaves(read, now()).also { episodes[show] = it }.byNumber[season to episode]
        }
    }

    companion object {
        private const val EPISODES_REREAD_MS = 10 * 60 * 1000L
        private const val TYPE_MOVIE = "1"
        private const val TYPE_EPISODE = "4"

        /** Titles per request. A whole library in one reply can be over 100 MB for a big server, more than a TV's heap. */
        internal const val PAGE_SIZE = 500

        /**
         * Reads [path] a page at a time and hands each page to [onPage], so only one page of titles is in memory at once
         * (with the ids read so far). Stops at the server's total, or at the first short or empty page when it gives no
         * total. A page holding only titles already read (a server that ignores the start it is asked for, even one that
         * sends two pages in turn) fails the read rather than looping for ever.
         */
        internal suspend fun forEachPage(
            fetch: suspend (path: String, params: Map<String, String>) -> PlexContainer,
            path: String,
            params: Map<String, String>,
            pageSize: Int = PAGE_SIZE,
            onPage: suspend (List<PlexMetadata>) -> Unit,
        ) {
            var offset = 0
            val seen = HashSet<String>()
            while (true) {
                val page = fetch(
                    path,
                    params + mapOf("X-Plex-Container-Start" to offset.toString(), "X-Plex-Container-Size" to pageSize.toString()),
                )
                if (page.metadata.isEmpty()) return
                val keys = page.metadata.map { it.ratingKey }
                if (offset > 0 && seen.containsAll(keys)) throw java.io.IOException("Plex sent the same page again for $path")
                seen += keys
                onPage(page.metadata)
                offset += page.metadata.size
                val total = page.totalSize
                if (if (total != null) offset >= total else page.metadata.size < pageSize) return
            }
        }
    }
}
