// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.ui.library.AddedFilter
import tv.halko.app.ui.library.JumpLetters
import tv.halko.app.ui.library.LengthFilter
import tv.halko.app.ui.library.LibraryFacets
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.LibraryViewModel
import tv.halko.app.ui.library.QualityFilter
import tv.halko.app.ui.library.SortChoice
import tv.halko.app.ui.library.StatusFilter
import tv.halko.app.ui.library.WatchedFilter
import kotlin.random.Random

/**
 * The library screens' spine (SQL) gives the same titles in the same order as merging, filtering and sorting the
 * whole library in memory did.
 */
class LibrarySpineTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)

    @After fun close() = sql.close()

    private val servers = listOf(SourceId("a"), SourceId("b"), SourceId("c"))
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    /** Libraries of made-up films and shows on three servers; about a third of the titles are on more than one. */
    private fun catalogue(seed: Int): Map<Pair<SourceId, String>, List<MediaItem>> {
        val r = Random(seed)
        val libraries = HashMap<Pair<SourceId, String>, MutableList<MediaItem>>()
        val genres = listOf("Drama", "drama", "Comedy", "Sci-Fi", "sci-fi", "Horror", "Documentary")
        val ratings = listOf("PG", "M", "MA 15+", "au/MA15+", "R", "G", null)
        val resolutions = listOf("SD", "720p", "1080p", "4K", null)
        val statuses = listOf("Returning Series", "Ended", "Canceled", "In Production", null)
        for (n in 1..240) {
            val type = if (n % 3 == 0) MediaType.SHOW else MediaType.MOVIE
            // Every title has a different name, so ties fall to the key alone in neither path.
            val title = listOf("The ", "", "A ", "", "").random(r) + listOf("Alpha", "Bravo", "Delta", "Echo", "Zulu", "9 Lives", "Éclair", "Mist").random(r) + " $n"
            val ids = when (r.nextInt(4)) {
                0 -> ExternalIds()
                1 -> ExternalIds(imdb = "tt$n")
                else -> ExternalIds(tmdb = n.toLong())
            }
            val copies = if (ids == ExternalIds()) 1 else 1 + (if (r.nextInt(3) == 0) 1 + r.nextInt(2) else 0)
            for (source in servers.shuffled(r).take(copies)) {
                fun <T> maybe(v: T): T? = if (r.nextInt(4) == 0) null else v
                val watched = r.nextInt(4) == 0
                val item = MediaItem(
                    ref = MediaRef(source, "${type.name.lowercase()}$n"),
                    type = type,
                    title = title,
                    year = maybe(1950 + r.nextInt(76)),
                    externalIds = ids,
                    watchState = WatchState(
                        watched = watched,
                        positionMs = if (!watched && r.nextInt(5) == 0) 60_000L * (1 + r.nextInt(50)) else 0L,
                        durationMs = maybe(60_000L * (60 + r.nextInt(120))),
                    ),
                    addedAtEpochMs = maybe(now - r.nextLong(200) * day),
                    contentRating = ratings.random(r),
                    genres = genres.shuffled(r).take(r.nextInt(3)),
                    rating = maybe((r.nextInt(100) / 10.0)),
                    ratings = listOfNotNull(maybe(Rating(Rating.Source.RT_CRITIC, r.nextInt(100).toFloat()))),
                    resolution = resolutions.random(r),
                    hdr = if (r.nextInt(5) == 0) "HDR10" else null,
                    showStatus = if (type == MediaType.SHOW) statuses.random(r) else null,
                    unwatchedCount = if (type == MediaType.SHOW) maybe(r.nextInt(20)) else null,
                    bitrateKbps = maybe(1000 + r.nextInt(40_000)),
                )
                val library = "${type.name.lowercase()}s"
                libraries.getOrPut(source to library) { ArrayList() } += item
            }
        }
        for ((key, items) in libraries) store.read(key.first, key.second, *items.toTypedArray())
        store.regroup()
        return libraries
    }

    /** What the library screen did before: merge, combine, filter, sort, keyed by each title's primary copy. */
    private fun before(items: List<MediaItem>, filters: LibraryFilters, sort: SortChoice, merged: Boolean): List<MediaRef> {
        val inTitleOrder = items.sortedBy { CatalogStore.sortTitle(it.title) }
        val cards = if (merged) CatalogManager.merge(inTitleOrder, servers).map(LibraryViewModel::combined) else inTitleOrder
        return LibraryViewModel.sortItems(cards.filter { filters.matches(it, now) }, sort).map { it.ref }
    }

    private fun after(scope: TitleScope, filters: LibraryFilters, sort: SortChoice): List<MediaRef> {
        val spine = store.spine(scope, filters, sort, now)
        val titles = store.window(scope, spine.keys.asList())
        return spine.keys.map { titles.getValue(it).primary.ref }
    }

    private val sorts = LibrarySort.entries.filter { it != LibrarySort.RANDOM }.flatMap { listOf(SortChoice(it), SortChoice(it, reversed = true)) }

    private val filters = listOf(
        LibraryFilters(),
        LibraryFilters(watched = WatchedFilter.UNWATCHED),
        LibraryFilters(watched = WatchedFilter.IN_PROGRESS),
        LibraryFilters(watched = WatchedFilter.WATCHED),
        LibraryFilters(genre = "Sci-Fi"),
        LibraryFilters(genre = "drama"),
        LibraryFilters(decade = 1980),
        LibraryFilters(ageRating = "MA15+"),
        LibraryFilters(ageRating = "PG"),
        LibraryFilters(ageRating = "no such rating"),
        LibraryFilters(minRating = 7),
        LibraryFilters(added = AddedFilter.MONTH),
        LibraryFilters(status = StatusFilter.AIRING),
        LibraryFilters(status = StatusFilter.ENDED),
        LibraryFilters(length = LengthFilter.SHORT),
        LibraryFilters(length = LengthFilter.MEDIUM),
        LibraryFilters(length = LengthFilter.LONG),
    ) + QualityFilter.entries.map { LibraryFilters(quality = it) } + listOf(
        LibraryFilters(watched = WatchedFilter.UNWATCHED, genre = "Comedy", minRating = 5),
        LibraryFilters(decade = 2000, quality = QualityFilter.FHD, added = AddedFilter.QUARTER),
    )

    @Test
    fun `a merged screen gives the titles and order the in-memory merge gave, for every filter and sort`() {
        val libraries = catalogue(seed = 1)
        for (type in listOf(MediaType.MOVIE, MediaType.SHOW)) {
            val mine = libraries.filterKeys { it.second == "${type.name.lowercase()}s" }
            val scope = TitleScope(mine.keys.toList(), setOf(type), servers, merged = true)
            val items = mine.values.flatten()
            for (f in filters) for (s in sorts) {
                assertEquals("$type $f $s", before(items, f, s, merged = true), after(scope, f, s))
            }
        }
    }

    @Test
    fun `one library's screen gives each copy, as before`() {
        val libraries = catalogue(seed = 2)
        val key = servers[1] to "movies"
        val scope = TitleScope(listOf(key), setOf(MediaType.MOVIE), servers, merged = false)
        for (f in filters) for (s in sorts) {
            assertEquals("$f $s", before(libraries.getValue(key), f, s, merged = false), after(scope, f, s))
        }
    }

    @Test
    fun `the A to Z spine knows where each jump letter starts, as the old list did`() {
        val libraries = catalogue(seed = 3)
        val key = servers[0] to "movies"
        val scope = TitleScope(listOf(key), setOf(MediaType.MOVIE), servers, merged = false)
        val spine = store.spine(scope, LibraryFilters(), SortChoice(LibrarySort.TITLE), now)
        val titles = store.window(scope, spine.keys.asList())
        val list = spine.keys.map { titles.getValue(it).primary }
        assertEquals(JumpLetters.present(list), spine.letters)
        for (letter in JumpLetters.ALL) assertEquals("$letter", JumpLetters.indexOf(list, letter), spine.indexOf(letter))
        assertTrue(libraries.getValue(key).isNotEmpty())
    }

    @Test
    fun `facets offer the values the old ones did`() {
        val libraries = catalogue(seed = 4)
        val key = servers[2] to "shows"
        val scope = TitleScope(listOf(key), setOf(MediaType.SHOW), servers, merged = false)
        val old = LibraryFacets.of(libraries.getValue(key))
        val (new, categories) = store.facets(scope)
        // The same genres; the spelling shown can differ when one title has a genre in two spellings (the store keeps one).
        assertEquals(old.genres.map { it.lowercase() }.toSet(), new.genres.map { it.lowercase() }.toSet())
        assertEquals(old.decades, new.decades)
        assertEquals(old.ageRatings, new.ageRatings)
        assertEquals(old.qualities, new.qualities)
        assertEquals(listOf(old.rated, old.added, old.status, old.length), listOf(new.rated, new.added, new.status, new.length))
        assertEquals(old.sorts, new.sorts)
        // A title with one genre in two spellings counted twice before; the store keeps one spelling.
        val oldCategories = tv.halko.app.ui.library.LibraryShelves.categories(libraries.getValue(key).map { it.copy(genres = it.genres.distinctBy { g -> g.lowercase() }) })
        assertEquals(oldCategories.map { it.genre.lowercase() to it.count }.toSet(), categories.map { it.genre.lowercase() to it.count }.toSet())
    }

    @Test
    fun `a copy added since the last regroup has a key of its own until it is numbered`() {
        catalogue(seed = 5)
        val extra = MediaItem(MediaRef(servers[0], "new1"), MediaType.MOVIE, "Brand new", externalIds = ExternalIds(tmdb = 999_999))
        store.addItems(servers[0], "movies", listOf(extra))
        val scope = TitleScope(listOf(servers[0] to "movies"), setOf(MediaType.MOVIE), servers, merged = true)
        val before = store.spine(scope, LibraryFilters(), SortChoice(LibrarySort.TITLE), now)
        val key = before.keys.single { store.window(scope, listOf(it)).getValue(it).primary.ref == extra.ref }
        assertTrue(key < 0)

        store.regroup()

        // Once numbered, its old key stands for nothing rather than for another title.
        assertEquals(emptyMap<Long, MergedTitle>(), store.window(scope, listOf(key)))
        val after = store.spine(scope, LibraryFilters(), SortChoice(LibrarySort.TITLE), now)
        assertTrue(after.keys.all { it > 0 })
    }

    @Test
    fun `a library shows every title it holds, whatever type its server gave it`() {
        val film = MediaItem(MediaRef(servers[0], "1"), MediaType.MOVIE, "A film")
        val odd = MediaItem(MediaRef(servers[0], "2"), MediaType.SHOW, "Filed as a show")
        store.read(servers[0], "films", film, odd)
        store.regroup()
        val scope = TitleScope(listOf(servers[0] to "films"), setOf(MediaType.MOVIE), servers, merged = false)

        val spine = store.spine(scope, LibraryFilters(), SortChoice(LibrarySort.TITLE), now)

        assertEquals(listOf("Filed as a show", "A film"), store.window(scope, spine.keys.asList()).let { w -> spine.keys.map { w.getValue(it).primary.title } })
    }

    @Test
    fun `one library's rows are built from each copy, two copies of a title included`() {
        val one = MediaItem(MediaRef(servers[0], "1"), MediaType.MOVIE, "Edition one", externalIds = ExternalIds(tmdb = 7))
        val two = MediaItem(MediaRef(servers[0], "2"), MediaType.MOVIE, "Edition two", externalIds = ExternalIds(tmdb = 7))
        store.read(servers[0], "films", one, two)
        store.regroup()
        val seen = ArrayList<String>()

        store.forEachTitle(TitleScope(listOf(servers[0] to "films"), setOf(MediaType.MOVIE), servers, merged = false), page = 1) { seen += it.primary.title }
        val merged = ArrayList<Int>()
        store.forEachTitle(TitleScope(listOf(servers[0] to "films"), setOf(MediaType.MOVIE), servers, merged = true)) { merged += it.copies.size }

        assertEquals(listOf("Edition one", "Edition two"), seen)
        assertEquals(listOf(2), merged)
    }

    @Test
    fun `random order keeps each title's place when another is added`() {
        val keys = LongArray(200) { it + 1L }
        val first = LibraryViewModel.ordered(Spine(keys), SortChoice(LibrarySort.RANDOM), seed = 42)
        val more = LibraryViewModel.ordered(Spine(keys + 500L), SortChoice(LibrarySort.RANDOM), seed = 42)
        assertEquals(first.keys.toList(), more.keys.filter { it != 500L })
        assertTrue(first.keys.toList() != keys.toList())
    }

    @Test
    fun `numbers survive the join in order, negative ones too`() {
        assertEquals(listOf(12L, -7L, 3L, 0L), NumberList.read("12,-7,3,0".byteInputStream()).toList())
        assertEquals(emptyList<Long>(), NumberList.read("".byteInputStream()).toList())
    }
}
