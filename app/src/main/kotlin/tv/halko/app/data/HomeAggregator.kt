// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.MediaSource.Capability
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

data class HomeRow(
    val kind: Kind,
    val items: List<MediaItem>,
    val title: String = kind.title,
    val id: String = kind.name,
    /** A server's row of collections; [items] is then empty. */
    val groups: List<tv.halko.app.core.model.MediaGroup> = emptyList(),
    /** A card at the row's end that opens more: Discover, or the whole watchlist. */
    val end: End? = null,
    /** A line under a card in place of its usual one (Coming soon: when it airs). */
    val captions: Map<tv.halko.app.core.model.MediaRef, String> = emptyMap(),
) {
    /** A row with only an end card still shows: the watchlist page has titles no server has yet. */
    val isEmpty: Boolean get() = items.isEmpty() && groups.isEmpty() && end == null

    enum class End(val label: String) {
        /** Discover, where the titles you don't have are. */
        DISCOVER("More in Discover"),
        /** The watchlist page: titles not out yet and ones on none of the servers too. */
        WATCHLIST("Whole watchlist"),
    }

    enum class Kind(val title: String) {
        CONTINUE_WATCHING("Continue watching"),
        WATCHLIST("Watchlist"),
        /** Episodes and films due soon, from the servers' calendars; none of them plays yet. */
        COMING_SOON("Coming soon"),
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
) {
    /** The Watchlist row with its end card, added on its own when Halko's watchlist has titles no server has. */
    fun withWatchlistEnd(saved: Boolean): HomeContent {
        if (!saved) return this
        val has = rows.any { it.kind == HomeRow.Kind.WATCHLIST }
        val marked = rows.map { if (it.kind == HomeRow.Kind.WATCHLIST) it.copy(end = HomeRow.End.WATCHLIST) else it }
        return copy(rows = if (has) marked else marked + HomeRow(HomeRow.Kind.WATCHLIST, emptyList(), end = HomeRow.End.WATCHLIST))
    }
}

/**
 * Builds the consolidated home rows across every source. All sources are queried in
 * parallel; a source that fails is reported in [HomeContent.failedSources] rather
 * than failing the whole screen, and [reach] is told which servers answered and which couldn't be reached.
 */
class HomeAggregator(
    private val reach: ServerReach? = null,
    /**
     * Where the servers' answers are read. They are parsed and turned into titles by whoever asks, which takes seconds
     * on a slow box: the app asks off the main thread, so the launch screen keeps moving meanwhile.
     */
    private val reading: CoroutineContext = EmptyCoroutineContext,
) {

    /** For each Continue watching card of the last load, the same title's entries on other servers, merged into it. */
    @Volatile
    private var onDeckCopies: Map<MediaRef, List<MediaItem>> = emptyMap()

    /** The other servers' entries behind the Continue watching card [ref], so taking it off reaches every copy. */
    fun continueCopies(ref: MediaRef): List<MediaItem> = onDeckCopies[ref].orEmpty()

    /**
     * The servers' taste rows ("Because you watched …", "More like …"), for Discover: each server's in turn, with
     * repeats under the same name dropped. A server that doesn't answer is left out.
     */
    suspend fun forYou(sources: List<MediaSource>): List<HomeRow> = coroutineScope {
        val rows = sources.map { s -> async { attempt { withContext(reading) { s.forYouRows() } }.orEmpty().map { s.id to it } } }.awaitAll().flatten()
            .map { (source, shelf) -> HomeRow(HomeRow.Kind.FOR_YOU, shelf.items, shelf.title, "${source.value}/${shelf.id}") }
        withoutRepeats(emptyList(), rows)
    }

    /** [extraWatchlist] adds watchlist titles from a sync service (MDBList), merged with the servers'. */
    suspend fun load(
        sources: List<MediaSource>,
        extraWatchlist: suspend () -> List<MediaItem> = { emptyList() },
        /** Skip the libraries' recently-added requests when that row is hidden and nothing is featured. */
        recentlyAdded: Boolean = true,
        /** Skip the favourites requests when that row is hidden. */
        favouritesRow: Boolean = true,
        /** Skip the servers' own Home rows when they're hidden. */
        serverRows: Boolean = true,
        /** Libraries ("server/library") the viewer hid from browsing: no recently-added row for them. */
        hiddenLibraries: Set<String> = emptySet(),
        /** The external ids of the given shows, as far as they're known: matches one episode's entries across servers. */
        showIds: suspend (Set<MediaRef>) -> Map<MediaRef, ExternalIds> = { emptyMap() },
    ): HomeContent = assemble(fetch(sources, extraWatchlist, recentlyAdded, favouritesRow, serverRows, showIds), hiddenLibraries)

    /**
     * What the servers sent for Home, before the rows are put together. Recently added is kept per library, so the
     * libraries outside Movies and TV Shows can be left out later ([assemble]) without asking the servers again.
     */
    class Fetched internal constructor(
        internal val deck: List<List<MediaItem>>,
        internal val watchlist: List<List<MediaItem>>,
        internal val recommended: List<List<MediaItem>>,
        internal val favourites: List<List<MediaItem>>,
        internal val recent: List<Pair<tv.halko.app.core.model.Library, List<MediaItem>>>,
        internal val server: List<Pair<SourceId, tv.halko.app.core.model.Shelf>>,
        internal val failed: Set<SourceId>,
        /** Recently added is still on its way: everything else is here (see [fetch]'s early). */
        val recentPending: Boolean = false,
        /** The libraries not asked for Recently added (see [fetch]'s skipLibraries): one that comes back needs a new fetch. */
        val skipped: Set<String> = emptySet(),
    )

    /** Asks every server for Home's rows at once; see [load] for the arguments. */
    suspend fun fetch(
        sources: List<MediaSource>,
        extraWatchlist: suspend () -> List<MediaItem> = { emptyList() },
        recentlyAdded: Boolean = true,
        favouritesRow: Boolean = true,
        serverRows: Boolean = true,
        showIds: suspend (Set<MediaRef>) -> Map<MediaRef, ExternalIds> = { emptyMap() },
        /** Continue watching's day limit, for servers that can leave out next episodes of shows not watched since. */
        nextUpSinceEpochMs: Long? = null,
        /**
         * Given everything but Recently added when that is the last to arrive, so Home can show the rest first: it needs a
         * server's whole library list before it can ask, and a slow server holds it back.
         */
        early: suspend (Fetched) -> Unit = {},
        /** The libraries ("server/library") known by then to be outside Movies and TV Shows: not asked for Recently added. */
        skipLibraries: () -> Set<String> = { emptySet() },
    ): Fetched = coroutineScope {
        val skipped = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val recent = async { if (recentlyAdded) recentByLibrary(sources) { skipLibraries().also(skipped::addAll) } else Gathered(emptyList(), emptySet()) to emptyList() }
        val onDeck = async { gather(sources, Capability.ON_DECK) { it.onDeck(nextUpSinceEpochMs) } }
        val watchlist = async { gather(sources, Capability.WATCHLIST) { it.watchlist() } }
        val external = async {
            try {
                tv.halko.app.data.diagnostics.StartTiming.timed({ "home: sync watchlist" }) { extraWatchlist() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
        val recommended = async { gather(sources, Capability.RECOMMENDED) { it.recommended() } }
        val favourites = async { if (favouritesRow) gather(sources, Capability.FAVOURITES) { it.favourites() } else Gathered(emptyList(), emptySet()) }
        val server = async {
            if (!serverRows) emptyList()
            else sources.map { s -> async { tv.halko.app.data.diagnostics.StartTiming.timed({ "home: server rows ${s::class.simpleName}" }) { attempt { withContext(reading) { s.homeRows() } } }.orEmpty().map { s.id to it } } }.awaitAll().flatten()
        }

        val d = onDeck.await()
        val deck = groupOnDeck(d.lists, tv.halko.app.data.diagnostics.StartTiming.timed({ "home: show ids" }) { knownShowIds(d.lists, showIds) })
        onDeckCopies = deck.filter { it.size > 1 }.associate { it.first().ref to it.drop(1) }
        val w = watchlist.await()
        val r = recommended.await()
        val f = favourites.await()
        val ext = external.await()
        val shelves = server.await()
        fun fetched(recentLists: List<Pair<tv.halko.app.core.model.Library, List<MediaItem>>>, recentFailed: Set<SourceId>, pending: Boolean) = Fetched(
            deck = deck,
            watchlist = w.lists + listOf(ext),
            recommended = r.lists,
            favourites = f.lists,
            recent = recentLists,
            server = shelves,
            failed = d.failed + w.failed + r.failed + f.failed + recentFailed,
            recentPending = pending,
            skipped = skipped.toSet(),
        )
        if (recentlyAdded && !recent.isCompleted) early(fetched(emptyList(), emptySet(), pending = true))
        val (recentGathered, recentLists) = recent.await()
        reach?.let { tell(it, listOf(d, w, r, f, recentGathered)) }
        fetched(recentLists, recentGathered.failed, pending = false)
    }

    /**
     * Home's rows from [fetched], with no recently-added row for the libraries in [hiddenLibraries] ("server/library").
     * Null while those aren't known yet: then there are no recently-added rows at all. With [known], only those libraries
     * have a recently-added row: the places came from a saved copy, and a library new since then isn't placed yet.
     * Continue watching leaves out titles not watched within [continueWithinDays] (0: keeps them all; [ContinueAge]).
     */
    fun assemble(
        fetched: Fetched,
        hiddenLibraries: Set<String>?,
        known: Set<String>? = null,
        continueWithinDays: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ): HomeContent {
        val own = listOf(
            HomeRow(HomeRow.Kind.CONTINUE_WATCHING, fetched.deck.filter { ContinueAge.keeps(it, continueWithinDays, nowMs) }.map { it.first() }),
            HomeRow(HomeRow.Kind.WATCHLIST, dedupe(interleave(fetched.watchlist))),
            HomeRow(HomeRow.Kind.FAVOURITES, dedupe(interleave(fetched.favourites))),
            HomeRow(HomeRow.Kind.RECOMMENDED, dedupe(interleave(fetched.recommended))),
        ).filter { it.items.isNotEmpty() } + hiddenLibraries?.let { recentRows(fetched.recent, it, known) }.orEmpty()
        return HomeContent(
            // Home is a list keyed by row id, so a server that sends two rows with one id gives one row.
            rows = (withScoresFromOtherRows(own) + withoutRepeats(
                own,
                fetched.server.map { (source, shelf) -> HomeRow(HomeRow.Kind.SERVER, shelf.items, shelf.title, "${source.value}/${shelf.id}", shelf.groups) },
            )).distinctBy { it.id },
            failedSources = fetched.failed,
        )
    }

    /**
     * Each library's recently added titles, from every server's libraries except those [skip] names. The libraries outside
     * Movies and TV Shows may not be known yet: then every library is asked, and [assemble] leaves them out.
     */
    private suspend fun recentByLibrary(sources: List<MediaSource>, skip: () -> Set<String>): Pair<Gathered, List<Pair<tv.halko.app.core.model.Library, List<MediaItem>>>> = coroutineScope {
        val perSource = sources.map { source ->
            async {
                try {
                    val libraries = tv.halko.app.data.diagnostics.StartTiming.timed({ "home: libraries ${source::class.simpleName}" }) { withContext(reading) { source.libraries() } }
                        .let { libs -> skip().let { hidden -> libs.filter { "${it.ref.source.value}/${it.ref.itemId}" !in hidden } } }
                    Triple(source.id, tv.halko.app.data.diagnostics.StartTiming.timed({ "home: recently added ${source::class.simpleName}" }) { libraries.map { lib -> async { lib to runCatchingLists { withContext(reading) { source.recentlyAdded(lib) } } } }.awaitAll() }, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Triple(source.id, null, e)
                }
            }
        }.awaitAll()
        Gathered(
            lists = emptyList(),
            failed = perSource.filter { it.second == null }.map { it.first }.toSet(),
            answered = perSource.filter { it.second != null }.map { it.first }.toSet(),
            errors = perSource.mapNotNull { (id, _, e) -> e?.let { id to it } },
        ) to perSource.flatMap { it.second.orEmpty() }
    }

    /** "Recently added in Movies", "… in TV Shows": one row per library name, merged across servers, leaving out [hidden]. */
    private fun recentRows(recent: List<Pair<tv.halko.app.core.model.Library, List<MediaItem>>>, hidden: Set<String>, known: Set<String>?): List<HomeRow> {
        val groups = LinkedHashMap<String, Pair<String, MutableList<List<MediaItem>>>>()
        recent.filter { (lib, _) -> "${lib.ref.source.value}/${lib.ref.itemId}".let { it !in hidden && (known == null || it in known) } }.forEach { (lib, items) ->
            val key = "${lib.type}:${lib.title.trim().lowercase()}"
            groups.getOrPut(key) { lib.title.trim() to mutableListOf() }.second += items
        }
        return groups.map { (key, value) ->
            HomeRow(HomeRow.Kind.RECENTLY_ADDED, dedupe(interleave(value.second)), "Recently added in ${value.first}", "recent:$key")
        }.filter { it.items.isNotEmpty() }
    }

    /**
     * One verdict per server for the whole load, since its requests finish in any order: a server that answered any
     * of them (even with an error) is there; one that answered none is offline if any request couldn't connect.
     */
    private fun tell(reach: ServerReach, results: List<Gathered>) {
        val answered = results.flatMap { it.answered }.toSet()
        val why = results.flatMap { it.errors }.groupBy({ it.first }, { ServerReach.why(it.second) })
        (answered + why.keys).forEach { id ->
            val reasons = why[id].orEmpty()
            reach.note(
                id,
                when {
                    id in answered || reasons.any { it == null } -> null
                    ServerReach.Why.OFFLINE in reasons -> ServerReach.Why.OFFLINE
                    else -> ServerReach.Why.NOT_ANSWERING
                },
            )
        }
    }

    private suspend fun runCatchingLists(fetch: suspend () -> List<MediaItem>): List<MediaItem> = try {
        fetch()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /** [answered]: the servers that answered; [errors]: why the others' requests failed. */
    private class Gathered(
        val lists: List<List<MediaItem>>,
        val failed: Set<SourceId>,
        val answered: Set<SourceId> = emptySet(),
        val errors: List<Pair<SourceId, Exception>> = emptyList(),
    )

    private suspend fun gather(
        sources: List<MediaSource>,
        capability: Capability,
        fetch: suspend (MediaSource) -> List<MediaItem>,
    ): Gathered = coroutineScope {
        val results = sources
            .filter { capability in it.capabilities }
            .map { source ->
                async {
                    try {
                        Triple(source.id, tv.halko.app.data.diagnostics.StartTiming.timed({ "home: $capability ${source::class.simpleName}" }) { withContext(reading) { fetch(source) } }, null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Triple(source.id, null, e)
                    }
                }
            }
            .awaitAll()
        Gathered(
            lists = results.mapNotNull { it.second },
            failed = results.filter { it.second == null }.map { it.first }.toSet(),
            answered = results.filter { it.second != null }.map { it.first }.toSet(),
            errors = results.mapNotNull { (id, _, e) -> e?.let { id to it } },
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

        private suspend fun knownShowIds(
            perSource: List<List<MediaItem>>,
            showIds: suspend (Set<MediaRef>) -> Map<MediaRef, ExternalIds>,
        ): Map<MediaRef, ExternalIds> {
            val shows = perSource.flatten().filter { it.type == MediaType.EPISODE }.mapNotNullTo(HashSet()) { it.showRef }
            if (shows.isEmpty()) return emptyMap()
            return try {
                showIds(shows)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyMap()
            }
        }

        /**
         * Continue watching across all servers, most recently watched first: each card with the same title's entries
         * on other servers after it. An episode matches by its own ids or, when [showIds] knows both shows, by its
         * show's ids with the same season and episode numbers.
         */
        fun groupOnDeck(perSource: List<List<MediaItem>>, showIds: Map<MediaRef, ExternalIds> = emptyMap()): List<List<MediaItem>> {
            val groups = ArrayList<MutableList<MediaItem>>()
            for (item in perSource.flatten().sortedByDescending { it.watchState.lastWatchedAtEpochMs ?: 0L }) {
                val group = groups.firstOrNull { g -> g.any { sameTitle(it, item) || sameEpisode(it, item, showIds) } }
                if (group != null) group += item else groups += mutableListOf(item)
            }
            return groups
        }

        private fun sameEpisode(a: MediaItem, b: MediaItem, showIds: Map<MediaRef, ExternalIds>): Boolean {
            if (a.type != MediaType.EPISODE || b.type != MediaType.EPISODE) return false
            if (a.seasonNumber == null || a.episodeNumber == null) return false
            if (a.seasonNumber != b.seasonNumber || a.episodeNumber != b.episodeNumber) return false
            val first = a.showRef?.let(showIds::get) ?: return false
            val second = b.showRef?.let(showIds::get) ?: return false
            return first.matches(second)
        }

        private fun sameTitle(a: MediaItem, b: MediaItem): Boolean =
            a.type == b.type && a.seasonNumber == b.seasonNumber && a.episodeNumber == b.episodeNumber && a.externalIds.matches(b.externalIds)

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
                val duplicate = kept.any { sameTitle(it, item) }
                if (!duplicate) kept += item
            }
            return kept
        }
    }
}
