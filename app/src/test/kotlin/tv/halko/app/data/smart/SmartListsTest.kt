// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.smart

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.CatalogManager

class SmartListsTest {
    private val now = 1_700_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    private fun film(
        id: String,
        server: String = "a",
        resolution: String? = null,
        watched: Boolean = false,
        position: Long = 0,
        genres: List<String> = emptyList(),
        year: Int? = 2020,
        score: Float? = null,
        hdr: String? = null,
        audio: String? = null,
        addedDaysAgo: Long? = null,
        tmdb: Long? = null,
        minutes: Long? = null,
        rated: String? = null,
        type: MediaType = MediaType.MOVIE,
    ) = MediaItem(
        MediaRef(SourceId(server), id), type, id, year = year, genres = genres, resolution = resolution, hdr = hdr, audio = audio,
        watchState = WatchState(watched = watched, positionMs = position, durationMs = minutes?.let { it * 60_000 }),
        ratings = listOfNotNull(score?.let { Rating(Rating.Source.IMDB, it) }),
        addedAtEpochMs = addedDaysAgo?.let { now - it * day }, externalIds = ExternalIds(tmdb = tmdb), contentRating = rated,
    )

    private fun ids(list: SmartList, vararg items: MediaItem) =
        SmartListEngine.items(list, CatalogManager.merge(items.toList()), now).map { it.ref.itemId }

    private val base = SmartList("l", "List", sort = SmartSort.TITLE)

    @Test
    fun `one unreadable smart list leaves the others in order`() {
        val lists = listOf(base, base.copy(id = "next"))
        val value = SmartList.encode(lists).replace("},{", "},{},{")
        assertEquals(lists, SmartList.decode(value))
        assertEquals(emptyList<SmartList>(), SmartList.decode("{}"))
    }

    @Test
    fun `recent releases stop at the current year`() {
        val list = base.copy(releasedWithinYears = 2)
        assertEquals(listOf("now"), ids(list, film("now", year = 2023), film("later", year = 2024)))
    }

    @Test
    fun `a higher numeric score on another copy counts`() {
        val imdb = film("one", score = 6f, tmdb = 1)
        val numeric = film("two", server = "b", tmdb = 1).copy(rating = 9.0)
        assertEquals(listOf("one"), ids(base.copy(minScore = 8), imdb, numeric))
    }

    @Test
    fun `unwatched 4K keeps only 4K titles nobody has watched on any server`() {
        val list = base.copy(watch = WatchRule.UNWATCHED, quality = QualityRule.UHD)
        assertEquals(
            listOf("new4k"),
            ids(
                list,
                film("new4k", resolution = "4K"),
                film("hd", resolution = "1080p"),
                film("seen", resolution = "4K", watched = true),
                // Watched on the other server counts.
                film("dup-4k", resolution = "4K", tmdb = 7),
                film("dup-hd", server = "b", watched = true, tmdb = 7),
            ),
        )
    }

    @Test
    fun `the copy that matches the quality is the one shown`() {
        val shown = SmartListEngine.items(
            base.copy(quality = QualityRule.UHD),
            CatalogManager.merge(listOf(film("hd", resolution = "1080p", tmdb = 1), film("uhd", server = "b", resolution = "2160p", tmdb = 1))),
            now,
        )
        assertEquals(listOf("uhd"), shown.map { it.ref.itemId })
    }

    @Test
    fun `genres, years, score, age rating, length and picture rules`() {
        val items = arrayOf(
            film("a", genres = listOf("Horror", "Comedy"), year = 1985, score = 8.1f, hdr = "DV", audio = "Atmos", rated = "M", minutes = 85),
            film("b", genres = listOf("Drama"), year = 2022, score = 6.0f, hdr = "HDR10", rated = "G", minutes = 160),
        )
        assertEquals(listOf("a"), ids(base.copy(genres = setOf("horror")), *items))
        assertEquals(listOf("b"), ids(base.copy(excludedGenres = setOf("Comedy")), *items))
        assertEquals(listOf("a"), ids(base.copy(decade = 1980), *items))
        assertEquals(listOf("b"), ids(base.copy(releasedWithinYears = 2), *items))
        assertEquals(listOf("a"), ids(base.copy(minScore = 8), *items))
        assertEquals(listOf("b"), ids(base.copy(contentRatings = setOf("G", "PG")), *items))
        // A rule saved with a country prefix or another spelling still finds the same rating.
        assertEquals(listOf("a"), ids(base.copy(contentRatings = setOf("au/M")), *items))
        assertEquals(listOf("b"), ids(base.copy(contentRatings = setOf("AU-G")), *items))
        assertEquals(listOf("a"), ids(base.copy(maxMinutes = 90), *items))
        assertEquals(listOf("a", "b"), ids(base.copy(picture = PictureRule.HDR), *items))
        assertEquals(listOf("a"), ids(base.copy(picture = PictureRule.DOLBY_VISION), *items))
        assertEquals(listOf("a"), ids(base.copy(atmos = true), *items))
    }

    @Test
    fun `a list saved with a rating the reader skips still matches the same text`() {
        val items = arrayOf(film("a", rated = "Not Rated"), film("b", rated = "G"))
        assertEquals(listOf("a"), ids(base.copy(contentRatings = setOf("Not Rated")), *items))
        assertEquals(listOf("a"), ids(base.copy(contentRatings = setOf("not rated")), *items))
    }

    @Test
    fun `type, watch state, recently added and server rules`() {
        val items = arrayOf(
            film("started", position = 100_000, addedDaysAgo = 3),
            film("done", watched = true, addedDaysAgo = 40),
            film("show", server = "b", type = MediaType.SHOW),
        )
        assertEquals(listOf("show"), ids(base.copy(titles = TitleRule.SHOWS), *items))
        assertEquals(listOf("started"), ids(base.copy(watch = WatchRule.IN_PROGRESS), *items))
        assertEquals(listOf("done"), ids(base.copy(watch = WatchRule.WATCHED), *items))
        assertEquals(listOf("started"), ids(base.copy(addedWithinDays = 30), *items))
        assertEquals(listOf("show"), ids(base.copy(server = "b"), *items))
    }

    @Test
    fun `sorts and limits`() {
        val items = arrayOf(film("b", score = 9f, year = 1990, addedDaysAgo = 5), film("a", score = 5f, year = 2024, addedDaysAgo = 1))
        assertEquals(listOf("a", "b"), ids(base, *items))
        assertEquals(listOf("b", "a"), ids(base.copy(sort = SmartSort.SCORE), *items))
        assertEquals(listOf("a", "b"), ids(base.copy(sort = SmartSort.ADDED), *items))
        assertEquals(listOf("a", "b"), ids(base.copy(sort = SmartSort.RELEASED), *items))
        assertEquals(listOf("b"), ids(base.copy(sort = SmartSort.SCORE, limit = 1), *items))
        val shuffled = base.copy(sort = SmartSort.RANDOM)
        assertEquals(ids(shuffled, *items), ids(shuffled, *items))
    }

    @Test
    fun `a list fed one title at a time keeps only the best, in order`() {
        val many = (1..60).map { film("f%02d".format(it), score = (it * 37 % 61) / 6f, year = 1950 + it * 7 % 70, addedDaysAgo = (it * 13 % 40).toLong()) }
        for (sort in listOf(SmartSort.SCORE, SmartSort.RELEASED, SmartSort.ADDED, SmartSort.TITLE)) {
            val list = base.copy(sort = sort, limit = 7)
            val picker = SmartListEngine.Picker(list, now)
            CatalogManager.merge(many.shuffled(java.util.Random(4))).forEach(picker::offer)
            val everything = CatalogManager.merge(many).mapNotNull { m -> m.primary.takeIf { true } }
            val expected = when (sort) {
                SmartSort.SCORE -> everything.sortedWith(compareByDescending<MediaItem> { it.ratings.first().value }.thenBy { it.title })
                SmartSort.RELEASED -> everything.sortedWith(compareByDescending<MediaItem> { it.year }.thenBy { it.title })
                SmartSort.ADDED -> everything.sortedWith(compareByDescending<MediaItem> { it.addedAtEpochMs }.thenBy { it.title })
                else -> everything.sortedBy { it.title }
            }.take(7).map { it.ref.itemId }
            assertEquals("$sort", expected, picker.result().map { it.ref.itemId })
        }
    }

    @Test
    fun `a random list keeps its order all day, whatever order titles arrive in, and changes the next day`() {
        val many = (1..40).map { film("f%02d".format(it)) }
        fun pick(at: Long, seed: Int) = SmartListEngine.Picker(base.copy(sort = SmartSort.RANDOM, limit = 10), at).also { p ->
            CatalogManager.merge(many.shuffled(java.util.Random(seed.toLong()))).forEach(p::offer)
        }.result().map { it.ref.itemId }

        assertEquals(pick(now, 1), pick(now + 1000, 2))
        assertEquals(10, pick(now, 1).size)
        assertEquals(false, pick(now, 1) == pick(now + day, 1))
    }

    @Test
    fun `lists survive saving, and unreadable data gives none`() {
        val lists = listOf(base.copy(watch = WatchRule.UNWATCHED, genres = setOf("Horror"), minScore = 7))
        assertEquals(lists, SmartList.decode(SmartList.encode(lists)))
        assertEquals(emptyList<SmartList>(), SmartList.decode("not json"))
        assertEquals(emptyList<SmartList>(), SmartList.decode(null))
    }

    @Test
    fun `names stay unique`() {
        val lists = listOf(base.copy(name = "Unwatched 4K"))
        assertEquals("Unwatched 4K 2", SmartList.uniqueName("Unwatched 4K", lists))
        assertEquals("New", SmartList.uniqueName("New", lists))
    }
}
