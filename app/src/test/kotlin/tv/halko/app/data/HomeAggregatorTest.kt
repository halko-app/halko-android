// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.Shelf
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession

class HomeAggregatorTest {

    private fun item(source: String, id: String, tmdb: Long? = null, watchedAt: Long? = null, type: MediaType = MediaType.MOVIE) =
        MediaItem(
            ref = MediaRef(SourceId(source), id),
            type = type,
            title = id,
            externalIds = ExternalIds(tmdb = tmdb),
            watchState = WatchState(lastWatchedAtEpochMs = watchedAt),
        )

    private class FakeSource(
        name: String,
        private val deck: List<MediaItem> = emptyList(),
        private val watch: List<MediaItem> = emptyList(),
        private val fail: Boolean = false,
        private val libs: List<Library> = emptyList(),
        private val recent: Map<String, List<MediaItem>> = emptyMap(),
        private val home: List<Shelf> = emptyList(),
        private val forYou: List<Shelf> = emptyList(),
        /** Every request fails with this: a server that can't be reached. */
        var unreachable: Exception? = null,
        /** Only Continue watching fails with this. */
        private val deckFailure: Exception? = null,
        /** Recently added waits for this, when given: a slow server. */
        private val recentGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
    ) : MediaSource {
        /** How many requests the server has had. */
        var requests = 0
        override suspend fun homeRows(): List<Shelf> = home
        override suspend fun forYouRows(): List<Shelf> = forYou
        override val id = SourceId(name)
        override val capabilities = setOf(MediaSource.Capability.ON_DECK, MediaSource.Capability.WATCHLIST)
        override suspend fun libraries(): List<Library> = unreachable?.let { throw it } ?: libs
        override suspend fun recentlyAdded(library: Library, limit: Int): List<MediaItem> {
            requests++
            recentGate?.await()
            return recent[library.title].orEmpty()
        }
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun onDeck(nextUpSinceEpochMs: Long?): List<MediaItem> {
            requests++
            (unreachable ?: deckFailure)?.let { throw it }
            return if (fail) error("offline") else deck
        }
        override suspend fun watchlist(): List<MediaItem> = unreachable?.let { throw it } ?: if (fail) error("offline") else watch
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    @Test
    fun onDeckIsMergedNewestFirstAndDeduplicatedAcrossServers() = runTest {
        val plex = FakeSource("plex", deck = listOf(item("plex", "a", tmdb = 1, watchedAt = 100), item("plex", "b", watchedAt = 300)))
        val silo = FakeSource("silo", deck = listOf(item("silo", "a2", tmdb = 1, watchedAt = 200)))

        val content = HomeAggregator().load(listOf(plex, silo))
        val onDeck = content.rows.single { it.kind == HomeRow.Kind.CONTINUE_WATCHING }.items

        // "a" and "a2" share tmdb=1; the more recently watched copy (silo) wins.
        assertEquals(listOf("b", "a2"), onDeck.map { it.ref.itemId })
    }

    private fun episode(source: String, id: String, show: String, season: Int, number: Int, watchedAt: Long, ids: ExternalIds = ExternalIds()) =
        MediaItem(
            ref = MediaRef(SourceId(source), id),
            type = MediaType.EPISODE,
            title = "Pilot",
            externalIds = ids,
            watchState = WatchState(lastWatchedAtEpochMs = watchedAt),
            showRef = MediaRef(SourceId(source), show),
            seasonNumber = season,
            episodeNumber = number,
        )

    @Test
    fun anEpisodeOnTwoServersIsOneCardMatchedByItsShow() = runTest {
        // One server's card has no ids of its own: the episode is matched through its show's ids.
        val silo = FakeSource("silo", deck = listOf(episode("silo", "e1", "s1", 1, 1, watchedAt = 200)))
        val plex = FakeSource(
            "plex",
            deck = listOf(
                episode("plex", "101", "77", 1, 1, watchedAt = 300, ids = ExternalIds(tvdb = 9001)),
                episode("plex", "102", "77", 1, 2, watchedAt = 100, ids = ExternalIds(tvdb = 9002)),
            ),
        )
        val shows = mapOf(MediaRef(SourceId("silo"), "s1") to ExternalIds(tvdb = 500), MediaRef(SourceId("plex"), "77") to ExternalIds(tvdb = 500))
        val aggregator = HomeAggregator()

        val content = aggregator.load(listOf(silo, plex), showIds = { refs -> shows.filterKeys { it in refs } })
        val onDeck = content.rows.single { it.kind == HomeRow.Kind.CONTINUE_WATCHING }.items

        // The most recent progress wins; another episode of the show stays its own card.
        assertEquals(listOf("101", "102"), onDeck.map { it.ref.itemId })
        assertEquals(listOf("e1"), aggregator.continueCopies(MediaRef(SourceId("plex"), "101")).map { it.ref.itemId })
        assertEquals(emptyList<MediaItem>(), aggregator.continueCopies(MediaRef(SourceId("plex"), "102")))
    }

    @Test
    fun episodesOfShowsWithoutKnownIdsStaySeparate() = runTest {
        val silo = FakeSource("silo", deck = listOf(episode("silo", "e1", "s1", 1, 1, watchedAt = 200)))
        val plex = FakeSource("plex", deck = listOf(episode("plex", "101", "77", 1, 1, watchedAt = 300, ids = ExternalIds(tvdb = 9001))))

        val content = HomeAggregator().load(listOf(silo, plex))
        val onDeck = content.rows.single { it.kind == HomeRow.Kind.CONTINUE_WATCHING }.items

        assertEquals(listOf("101", "e1"), onDeck.map { it.ref.itemId })
    }

    @Test
    fun serverRowsOfCollectionsKeepTheirPlace() = runTest {
        val group = MediaGroup(MediaRef(SourceId("silo"), "c1"), MediaGroup.Kind.COLLECTION, "Space")
        val silo = FakeSource(
            "silo",
            home = listOf(
                Shelf("a", "Halloween", listOf(item("silo", "x"))),
                Shelf("b", "Franchises", emptyList(), listOf(group)),
                Shelf("c", "Nothing", emptyList()),
                Shelf("d", "Crime", listOf(item("silo", "y"))),
            ),
        )

        val rows = HomeAggregator().load(listOf(silo)).rows.filter { it.kind == HomeRow.Kind.SERVER }

        assertEquals(listOf("Halloween", "Franchises", "Crime"), rows.map { it.title })
        assertEquals(listOf(group), rows[1].groups)
    }

    @Test
    fun failingSourceIsReportedWithoutBreakingOthers() = runTest {
        val ok = FakeSource("ok", watch = listOf(item("ok", "x")))
        val down = FakeSource("down", fail = true)

        val content = HomeAggregator().load(listOf(ok, down))

        assertEquals(setOf(SourceId("down")), content.failedSources)
        assertEquals(listOf("x"), content.rows.single { it.kind == HomeRow.Kind.WATCHLIST }.items.map { it.ref.itemId })
    }

    @Test
    fun onlyAServerThatCouldNotBeReachedIsMarkedOffline() = runTest {
        val reach = ServerReach()
        val ok = FakeSource("ok", watch = listOf(item("ok", "x")))
        val refused = FakeSource("refused", unreachable = java.net.ConnectException("Connection refused"))
        // It answered, with an error: it's there.
        val broken = FakeSource("broken", fail = true)
        reach.failed(SourceId("ok"), java.net.ConnectException())

        HomeAggregator(reach).load(listOf(ok, refused, broken))

        assertEquals(setOf(SourceId("refused")), reach.offline.value)
    }

    @Test
    fun aServerThatAnsweredAnyRequestIsNotOfflineWhateverTheOrder() = runTest {
        val reach = ServerReach()
        val flaky = FakeSource("flaky", watch = listOf(item("flaky", "x")), deckFailure = java.net.ConnectException())

        HomeAggregator(reach).load(listOf(flaky))

        assertEquals(emptySet<SourceId>(), reach.offline.value)
    }

    @Test
    fun aServerBackOnIsClearedWhenAskedAgain() = runTest {
        val reach = ServerReach()
        val den = FakeSource("den", unreachable = java.net.ConnectException())
        val box = FakeSource("box", unreachable = java.net.ConnectException())
        reach.failed(den.id, java.net.ConnectException())
        reach.failed(box.id, java.net.ConnectException())

        den.unreachable = null
        reach.recheck(listOf(den, box))

        assertEquals(setOf(SourceId("box")), reach.offline.value)
    }

    @Test
    fun interleaveAlternatesSources() {
        val merged = HomeAggregator.interleave(
            listOf(
                listOf(item("p", "p1"), item("p", "p2"), item("p", "p3")),
                listOf(item("s", "s1")),
            ),
        )
        assertEquals(listOf("p1", "s1", "p2", "p3"), merged.map { it.ref.itemId })
    }

    @Test
    fun aFilmWithoutScoresBorrowsThemFromTheSameFilmInAnotherRow() {
        val rated = item("s", "film", tmdb = 7).copy(ratings = listOf(Rating(Rating.Source.TMDB, 7.5f)))
        val bare = item("p", "film2", tmdb = 7)
        val other = item("p", "other", tmdb = 8)
        val rows = HomeAggregator.withScoresFromOtherRows(
            listOf(HomeRow(HomeRow.Kind.CONTINUE_WATCHING, listOf(bare, other)), HomeRow(HomeRow.Kind.RECOMMENDED, listOf(rated))),
        )
        assertEquals(rated.ratings, rows[0].items[0].ratings)
        assertEquals(emptyList<Rating>(), rows[0].items[1].ratings)
    }

    @Test
    fun itemsWithoutIdsOrOfDifferentTypesAreNotMerged() {
        val items = listOf(
            item("p", "1"),
            item("s", "2"),
            item("p", "3", tmdb = 9, type = MediaType.MOVIE),
            item("s", "4", tmdb = 9, type = MediaType.SHOW),
        )
        assertEquals(4, HomeAggregator.dedupe(items).size)
    }

    @Test
    fun recentlyAddedSharesOneRowPerLibraryNameAcrossServers() = runTest {
        fun lib(source: String, title: String, type: MediaType) = Library(MediaRef(SourceId(source), title), title, type)
        val plex = FakeSource(
            "plex",
            libs = listOf(lib("plex", "Movies", MediaType.MOVIE), lib("plex", "TV Shows", MediaType.SHOW)),
            recent = mapOf("Movies" to listOf(item("plex", "m1", tmdb = 1)), "TV Shows" to listOf(item("plex", "s1", type = MediaType.SHOW))),
        )
        val silo = FakeSource(
            "silo",
            libs = listOf(lib("silo", "movies ", MediaType.MOVIE)),
            recent = mapOf("movies " to listOf(item("silo", "m1-copy", tmdb = 1), item("silo", "m2"))),
        )
        val rows = HomeAggregator().load(listOf(plex, silo)).rows.filter { it.kind == HomeRow.Kind.RECENTLY_ADDED }
        assertEquals(listOf("Recently added in Movies", "Recently added in TV Shows"), rows.map { it.title })
        // The same film on both servers shows once.
        assertEquals(listOf("m1", "m2"), rows.first().items.map { it.ref.itemId })
    }


    @Test
    fun `hidden libraries get no recently added row`() = runTest {
        val films = Library(MediaRef(SourceId("plex"), "1"), "Movies", MediaType.MOVIE)
        val hidden = Library(MediaRef(SourceId("plex"), "2"), "Home videos", MediaType.MOVIE)
        val plex = FakeSource(
            "plex",
            libs = listOf(films, hidden),
            recent = mapOf("Movies" to listOf(item("plex", "m")), "Home videos" to listOf(item("plex", "h"))),
        )

        val rows = HomeAggregator().load(listOf(plex), hiddenLibraries = setOf("plex/2")).rows
            .filter { it.kind == HomeRow.Kind.RECENTLY_ADDED }

        assertEquals(listOf("Recently added in Movies"), rows.map { it.title })
    }

    @Test
    fun `new hidden libraries are put together from one fetch without asking the servers again`() = runTest {
        val films = Library(MediaRef(SourceId("plex"), "1"), "Movies", MediaType.MOVIE)
        val other = Library(MediaRef(SourceId("plex"), "2"), "Home videos", MediaType.MOVIE)
        val plex = FakeSource(
            "plex",
            libs = listOf(films, other),
            recent = mapOf("Movies" to listOf(item("plex", "m")), "Home videos" to listOf(item("plex", "h"))),
        )
        val aggregator = HomeAggregator()
        val fetched = aggregator.fetch(listOf(plex))
        val asked = plex.requests
        fun recentTitles(hidden: Set<String>?) = aggregator.assemble(fetched, hidden).rows
            .filter { it.kind == HomeRow.Kind.RECENTLY_ADDED }.map { it.title }

        // Not known yet: no recently added rows at all, so nothing from a library outside Movies and TV Shows slips in.
        assertEquals(emptyList<String>(), recentTitles(null))
        assertEquals(listOf("Recently added in Movies"), recentTitles(setOf("plex/2")))
        assertEquals(listOf("Recently added in Movies", "Recently added in Home videos"), recentTitles(emptySet()))
        assertEquals(asked, plex.requests)
    }

    @Test
    fun `everything but a slow recently added is handed over first`() = runTest {
        val films = Library(MediaRef(SourceId("plex"), "1"), "Movies", MediaType.MOVIE)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val plex = FakeSource(
            "plex",
            deck = listOf(item("plex", "d")),
            libs = listOf(films),
            recent = mapOf("Movies" to listOf(item("plex", "m"))),
            recentGate = gate,
        )
        val aggregator = HomeAggregator()
        val early = mutableListOf<HomeAggregator.Fetched>()

        val last = aggregator.fetch(listOf(plex), early = { early += it; gate.complete(Unit) })

        val first = early.single()
        assertTrue(first.recentPending)
        assertEquals(listOf(HomeRow.Kind.CONTINUE_WATCHING), aggregator.assemble(first, emptySet()).rows.map { it.kind })
        assertTrue(!last.recentPending)
        assertEquals(
            listOf(HomeRow.Kind.CONTINUE_WATCHING, HomeRow.Kind.RECENTLY_ADDED),
            aggregator.assemble(last, emptySet()).rows.map { it.kind },
        )
    }

    @Test
    fun `libraries already known to be outside Movies and TV Shows are not asked for recently added`() = runTest {
        val films = Library(MediaRef(SourceId("plex"), "1"), "Movies", MediaType.MOVIE)
        val music = Library(MediaRef(SourceId("plex"), "2"), "Music", MediaType.MOVIE)
        val plex = FakeSource("plex", libs = listOf(films, music), recent = mapOf("Movies" to listOf(item("plex", "m"))))

        val fetched = HomeAggregator().fetch(listOf(plex), skipLibraries = { setOf("plex/2") })

        // Continue watching and Movies' recently added: two requests, none for Music.
        assertEquals(2, plex.requests)
        // Kept, so Music moved into Movies later is asked for.
        assertEquals(setOf("plex/2"), fetched.skipped)
    }

    @Test
    fun `a library new since the saved places has no recently added row until its place is known`() = runTest {
        val films = Library(MediaRef(SourceId("plex"), "1"), "Movies", MediaType.MOVIE)
        val added = Library(MediaRef(SourceId("plex"), "3"), "Late night", MediaType.MOVIE)
        val plex = FakeSource(
            "plex",
            libs = listOf(films, added),
            recent = mapOf("Movies" to listOf(item("plex", "m")), "Late night" to listOf(item("plex", "n"))),
        )
        val aggregator = HomeAggregator()
        val fetched = aggregator.fetch(listOf(plex))
        fun recentTitles(known: Set<String>?) = aggregator.assemble(fetched, emptySet(), known).rows
            .filter { it.kind == HomeRow.Kind.RECENTLY_ADDED }.map { it.title }

        assertEquals(listOf("Recently added in Movies"), recentTitles(setOf("plex/1")))
        assertEquals(listOf("Recently added in Movies", "Recently added in Late night"), recentTitles(null))
    }

    @Test
    fun `nothing is handed over early when recently added is not asked for`() = runTest {
        val plex = FakeSource("plex", deck = listOf(item("plex", "d")))
        val early = mutableListOf<HomeAggregator.Fetched>()

        HomeAggregator().fetch(listOf(plex), recentlyAdded = false, early = { early += it })

        assertEquals(emptyList<HomeAggregator.Fetched>(), early)
    }

    @Test
    fun twoRowsFromOneServerWithOneIdGiveOneRow() = runTest {
        val silo = FakeSource(
            "silo",
            forYou = listOf(
                Shelf("foryou:1", "Because you watched Trinity", listOf(item("silo", "x"))),
                Shelf("foryou:1", "Because you liked Trinity", listOf(item("silo", "y"))),
            ),
        )

        val rows = HomeAggregator().forYou(listOf(silo))

        assertEquals(rows.map { it.id }.distinct(), rows.map { it.id })
        assertEquals(listOf("Because you watched Trinity"), rows.filter { it.kind == HomeRow.Kind.FOR_YOU }.map { it.title })
    }

    @Test
    fun tasteRowsAreForDiscoverNotHome() = runTest {
        val silo = FakeSource("silo", forYou = listOf(Shelf("foryou:1", "Because you watched Trinity", listOf(item("silo", "x")))))
        assertTrue(HomeAggregator().load(listOf(silo)).rows.none { it.kind == HomeRow.Kind.FOR_YOU })
        assertEquals(1, HomeAggregator().forYou(listOf(silo)).size)
    }

    @Test
    fun continueWatchingLeavesOutTitlesPastTheDayLimit() = runTest {
        val day = 24 * 60 * 60 * 1000L
        val now = 1_000 * day
        val plex = FakeSource("plex", deck = listOf(item("plex", "old", watchedAt = now - 400 * day), item("plex", "recent", watchedAt = now - 2 * day)))
        val aggregator = HomeAggregator()
        val fetched = aggregator.fetch(listOf(plex))
        fun row(days: Int) = aggregator.assemble(fetched, emptySet(), continueWithinDays = days, nowMs = now).rows
            .first { it.kind == HomeRow.Kind.CONTINUE_WATCHING }.items.map { it.title }
        assertEquals(listOf("old", "recent"), row(0).sorted())
        assertEquals(listOf("recent"), row(30))
    }
}

class CatalogMergeTest {
    private fun item(source: String, id: String, imdb: String? = null, tmdb: Long? = null) = MediaItem(
        ref = MediaRef(SourceId(source), id),
        type = MediaType.MOVIE,
        title = id,
        externalIds = ExternalIds(imdb = imdb, tmdb = tmdb),
    )

    @Test
    fun copiesOnSeveralServersMergeIntoOneTitle() {
        val merged = tv.halko.app.data.catalog.CatalogManager.merge(
            listOf(
                item("plex", "a", imdb = "tt1"),
                item("silo", "b", tmdb = 9, imdb = "tt1"), // same film, matched by IMDb
                item("silo", "c", tmdb = 9), // matched via TMDB through the previous copy
                item("plex", "d"), // no ids: never merged
                item("silo", "e"),
            ),
        )
        assertEquals(3, merged.size)
        assertEquals(listOf("a", "b", "c"), merged[0].copies.map { it.ref.itemId })
    }

    @Test
    fun sortTitleIgnoresLeadingArticles() {
        assertEquals("matrix", tv.halko.app.data.catalog.CatalogStore.sortTitle("The Matrix"))
        assertEquals("beautiful mind", tv.halko.app.data.catalog.CatalogStore.sortTitle("A Beautiful Mind"))
        assertEquals("theodore", tv.halko.app.data.catalog.CatalogStore.sortTitle("Theodore"))
    }

    @Test
    fun `server rows already on Home by name are left out`() {
        val a = item("s", "a")
        val shown = listOf(HomeRow(HomeRow.Kind.FOR_YOU, listOf(a), "Because you watched Heat", "s/foryou:1"))
        val candidates = listOf(
            HomeRow(HomeRow.Kind.SERVER, listOf(a), "because you watched heat ", "s/home:1"),
            HomeRow(HomeRow.Kind.SERVER, listOf(a), "Halloween", "s/home:2"),
            HomeRow(HomeRow.Kind.SERVER, listOf(a), "Halloween", "p/hub:0"),
            HomeRow(HomeRow.Kind.SERVER, emptyList(), "Empty", "s/home:3"),
        )
        assertEquals(listOf("s/home:2"), HomeAggregator.withoutRepeats(shown, candidates).map { it.id })
    }

}
