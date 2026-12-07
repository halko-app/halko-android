// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.MediaSource.Capability

data class HomeRow(
    val kind: Kind,
    val items: List<MediaItem>,
    val title: String = kind.title,
    val id: String = kind.name,
    /** A server's row of collections; [items] is then empty. */
    val groups: List<tv.halko.app.core.model.MediaGroup> = emptyList(),
    /** The row ends with a card that opens Discover, where the titles you don't have are. */
    val opensDiscover: Boolean = false,
) {
    val isEmpty: Boolean get() = items.isEmpty() && groups.isEmpty()

    enum class Kind(val title: String) {
        CONTINUE_WATCHING("Continue watching"),
        WATCHLIST("Watchlist"),
        /** This week's trending films and shows that the servers have. */
        TRENDING("Trending now"),
        FAVOURITES("Favourites"),
        /** The viewer's own rows, made from rules. */
        SMART("Smart list"),
        /** Lists from online services and uploaded exports: one row each. */
        ONLINE("Online list"),
        RECOMMENDED("Recommended"),
        /** Taste rows from servers that make them (Silo): one row each. */
        FOR_YOU("More for you"),
        /** Rows from the servers' own Home (Silo sections, Plex hubs): one row each. */
        SERVER("From your servers"),
        /** One per library; libraries with the same name on several servers share a row. */
        RECENTLY_ADDED("Recently added"),
    }
}

data class HomeContent(
    val rows: List<HomeRow>,
    val failedSources: Set<SourceId>,
)

/**
 * Builds the consolidated home rows across every source. All sources are queried in
 * parallel; a source that fails is reported in [HomeContent.failedSources] rather
 * than failing the whole screen.
 */
class HomeAggregator {

    /** [extraWatchlist] adds watchlist titles from a sync service (MDBList), merged with the servers'. */
    suspend fun load(
        sources: List<MediaSource>,
        extraWatchlist: suspend () -> List<MediaItem> = { emptyList() },
        /** Skip the libraries' recently-added requests when that row is hidden and nothing is featured. */
        recentlyAdded: Boolean = true,
        /** Skip the favourites requests when that row is hidden. */
        favouritesRow: Boolean = true,
        /** Skip the taste-row requests when those rows are hidden. */
        forYouRows: Boolean = true,
        /** Skip the servers' own Home rows when they're hidden. */
        serverRows: Boolean = true,
        /** Libraries ("server/library") the viewer hid from browsing: no recently-added row for them. */
        hiddenLibraries: Set<String> = emptySet(),
    ): HomeContent = coroutineScope {
        val recent = async { if (recentlyAdded) recentRows(sources, hiddenLibraries) else Gathered(emptyList(), emptySet()) to emptyList<HomeRow>() }
        val onDeck = async { gather(sources, Capability.ON_DECK) { it.onDeck() } }
        val watchlist = async { gather(sources, Capability.WATCHLIST) { it.watchlist() } }
        val external = async {
            try {
                extraWatchlist()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
        val recommended = async { gather(sources, Capability.RECOMMENDED) { it.recommended() } }
        val favourites = async { if (favouritesRow) gather(sources, Capability.FAVOURITES) { it.favourites() } else Gathered(emptyList(), emptySet()) }
        val forYou = async {
            if (!forYouRows) emptyList()
            else sources.map { s -> async { attempt { s.forYouRows() }.orEmpty().map { s.id to it } } }.awaitAll().flatten()
        }
        val server = async {
            if (!serverRows) emptyList()
            else sources.map { s -> async { attempt { s.homeRows() }.orEmpty().map { s.id to it } } }.awaitAll().flatten()
        }

        val d = onDeck.await()
        val w = watchlist.await()
        val r = recommended.await()
        val f = favourites.await()
        val (recentGathered, recentRows) = recent.await()
        val recommendedItems = dedupe(interleave(r.lists))

        val own = listOf(
            HomeRow(HomeRow.Kind.CONTINUE_WATCHING, mergeOnDeck(d.lists)),
            HomeRow(HomeRow.Kind.WATCHLIST, dedupe(interleave(w.lists + listOf(external.await())))),
            HomeRow(HomeRow.Kind.FAVOURITES, dedupe(interleave(f.lists))),
            HomeRow(HomeRow.Kind.RECOMMENDED, recommendedItems),
        ).filter { it.items.isNotEmpty() } + recentRows +
            forYou.await().map { (source, shelf) -> HomeRow(HomeRow.Kind.FOR_YOU, shelf.items, shelf.title, "${source.value}/${shelf.id}") }
        HomeContent(
            // Home is a list keyed by row id, so a server that sends two rows with one id gives one row.
            rows = (withScoresFromOtherRows(own) + withoutRepeats(
                own,
                server.await().map { (source, shelf) -> HomeRow(HomeRow.Kind.SERVER, shelf.items, shelf.title, "${source.value}/${shelf.id}", shelf.groups) },
            )).distinctBy { it.id },
            failedSources = d.failed + w.failed + r.failed + f.failed + recentGathered.failed,
        )
    }

    /** "Recently added in Movies", "… in TV Shows": one row per library name, merged across servers. */
    private suspend fun recentRows(sources: List<MediaSource>, hidden: Set<String>): Pair<Gathered, List<HomeRow>> = coroutineScope {
        val perSource = sources.map { source ->
            async {
                try {
                    val libraries = source.libraries().filter { "${it.ref.source.value}/${it.ref.itemId}" !in hidden }
                    source.id to libraries.map { lib -> async { lib to runCatchingLists { source.recentlyAdded(lib) } } }.awaitAll()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    source.id to null
                }
            }
        }.awaitAll()
        val groups = LinkedHashMap<String, Pair<String, MutableList<List<MediaItem>>>>()
        perSource.forEach { (_, libs) ->
            libs?.forEach { (lib, items) ->
                val key = "${lib.type}:${lib.title.trim().lowercase()}"
                groups.getOrPut(key) { lib.title.trim() to mutableListOf() }.second += items
            }
        }
        val rows = groups.map { (key, value) ->
            HomeRow(HomeRow.Kind.RECENTLY_ADDED, dedupe(interleave(value.second)), "Recently added in ${value.first}", "recent:$key")
        }.filter { it.items.isNotEmpty() }
        Gathered(emptyList(), perSource.filter { it.second == null }.map { it.first }.toSet()) to rows
    }

    private suspend fun runCatchingLists(fetch: suspend () -> List<MediaItem>): List<MediaItem> = try {
        fetch()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    private class Gathered(val lists: List<List<MediaItem>>, val failed: Set<SourceId>)

    private suspend fun gather(
        sources: List<MediaSource>,
        capability: Capability,
        fetch: suspend (MediaSource) -> List<MediaItem>,
    ): Gathered = coroutineScope {
        val results = sources
            .filter { capability in it.capabilities }
            .map { source ->
                async {
                    val items = try {
                        fetch(source)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    source.id to items
                }
            }
            .awaitAll()
        Gathered(
            lists = results.mapNotNull { it.second },
            failed = results.filter { it.second == null }.map { it.first }.toSet(),
        )
    }

    companion object {
        /**
         * Drops server rows already on Home under the same name ("Because you watched …" from both Silo's For You
         * and its Home sections), and repeats among themselves.
         */
        fun withoutRepeats(shown: List<HomeRow>, candidates: List<HomeRow>): List<HomeRow> {
            val titles = shown.mapTo(HashSet()) { it.title.trim().lowercase() }
            val ids = HashSet<String>()
            return candidates.filter { !it.isEmpty && titles.add(it.title.trim().lowercase()) && ids.add(it.id) }
        }

        /**
         * A server's Continue watching entry often has no scores while the same film in another row does, so its name
         * would not take the score's colour. Films without scores borrow them from the same film elsewhere on Home.
         */
        fun withScoresFromOtherRows(rows: List<HomeRow>): List<HomeRow> {
            val scored = rows.flatMap { it.items }.filter { it.ratings.isNotEmpty() && it.type == MediaType.MOVIE }
            if (scored.isEmpty()) return rows
            return rows.map { row ->
                if (row.items.none { it.ratings.isEmpty() && it.type == MediaType.MOVIE }) row
                else row.copy(items = row.items.map { item ->
                    if (item.ratings.isNotEmpty() || item.type != MediaType.MOVIE) item
                    else scored.firstOrNull { it.externalIds.matches(item.externalIds) || (it.year != null && it.year == item.year && it.title.equals(item.title, ignoreCase = true)) }?.let { item.copy(ratings = it.ratings) } ?: item
                })
            }
        }

        /** Most recently watched first, across all servers. */
        fun mergeOnDeck(perSource: List<List<MediaItem>>): List<MediaItem> =
            dedupe(perSource.flatten().sortedByDescending { it.watchState.lastWatchedAtEpochMs ?: 0L })

        /** Round-robin so no single server dominates the start of a row. */
        fun interleave(perSource: List<List<MediaItem>>): List<MediaItem> {
            val out = ArrayList<MediaItem>(perSource.sumOf { it.size })
            val longest = perSource.maxOfOrNull { it.size } ?: 0
            for (i in 0 until longest) perSource.forEach { list -> list.getOrNull(i)?.let(out::add) }
            return out
        }

        /**
         * Drops later items that are the same title as an earlier one (same type, a shared
         * external id and, for episodes, the same season/episode). Items without external
         * ids are never merged.
         */
        fun dedupe(items: List<MediaItem>): List<MediaItem> {
            val kept = ArrayList<MediaItem>(items.size)
            for (item in items) {
                val duplicate = kept.any { k ->
                    k.type == item.type &&
                        k.seasonNumber == item.seasonNumber &&
                        k.episodeNumber == item.episodeNumber &&
                        k.externalIds.matches(item.externalIds)
                }
                if (!duplicate) kept += item
            }
            return kept
        }
    }
}
