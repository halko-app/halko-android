// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class LibraryChoicesTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day

    private fun item(
        title: String,
        type: MediaType = MediaType.MOVIE,
        watched: Boolean = false,
        positionMs: Long = 0,
        durationMs: Long? = null,
        resolution: String? = null,
        hdr: String? = null,
        ageRating: String? = null,
        addedDaysAgo: Int? = null,
        status: String? = null,
        year: Int? = null,
        rating: Double? = null,
    ) = MediaItem(
        ref = MediaRef(SourceId("den"), title),
        type = type,
        title = title,
        year = year,
        rating = rating,
        watchState = WatchState(watched = watched, positionMs = positionMs, durationMs = durationMs),
        resolution = resolution,
        hdr = hdr,
        contentRating = ageRating,
        addedAtEpochMs = addedDaysAgo?.let { now - it * day },
        showStatus = status,
    )

    @Test
    fun `watched filter tells unwatched, in progress and watched apart`() {
        val fresh = item("A")
        val started = item("B", positionMs = 60_000)
        val done = item("C", watched = true)
        fun pick(w: WatchedFilter) = listOf(fresh, started, done).filter { LibraryFilters(watched = w).matches(it, now) }.map { it.title }
        assertEquals(listOf("A", "B"), pick(WatchedFilter.UNWATCHED))
        assertEquals(listOf("B"), pick(WatchedFilter.IN_PROGRESS))
        assertEquals(listOf("C"), pick(WatchedFilter.WATCHED))
        assertEquals(listOf("A", "B", "C"), pick(WatchedFilter.ANY))
    }

    @Test
    fun `quality filter reads the resolution, and HDR on its own`() {
        val uhd = item("A", resolution = "2160p", hdr = "Dolby Vision")
        val fhd = item("B", resolution = "1080p")
        val sd = item("C", resolution = "480p")
        fun pick(q: QualityFilter) = listOf(uhd, fhd, sd).filter { LibraryFilters(quality = q).matches(it, now) }.map { it.title }
        assertEquals(listOf("A"), pick(QualityFilter.UHD))
        assertEquals(listOf("B"), pick(QualityFilter.FHD))
        assertEquals(listOf("C"), pick(QualityFilter.SD))
        assertEquals(listOf("A"), pick(QualityFilter.HDR))
    }

    @Test
    fun `age rating, added, status and length filters`() {
        assertTrue(LibraryFilters(ageRating = "M").matches(item("A", ageRating = "m"), now))
        assertFalse(LibraryFilters(ageRating = "M").matches(item("A", ageRating = "MA 15+"), now))
        assertTrue(LibraryFilters(added = AddedFilter.WEEK).matches(item("A", addedDaysAgo = 3), now))
        assertFalse(LibraryFilters(added = AddedFilter.WEEK).matches(item("A", addedDaysAgo = 10), now))
        assertFalse(LibraryFilters(added = AddedFilter.WEEK).matches(item("A"), now))
        assertTrue(LibraryFilters(status = StatusFilter.AIRING).matches(item("S", MediaType.SHOW, status = "Continuing"), now))
        assertTrue(LibraryFilters(status = StatusFilter.ENDED).matches(item("S", MediaType.SHOW, status = "cancelled"), now))
        assertFalse(LibraryFilters(status = StatusFilter.ENDED).matches(item("S", MediaType.SHOW, status = "returning"), now))
        val min = 60_000L
        assertTrue(LibraryFilters(length = LengthFilter.SHORT).matches(item("A", durationMs = 85 * min), now))
        assertTrue(LibraryFilters(length = LengthFilter.MEDIUM).matches(item("A", durationMs = 90 * min), now))
        assertTrue(LibraryFilters(length = LengthFilter.LONG).matches(item("A", durationMs = 121 * min), now))
        assertFalse(LibraryFilters(length = LengthFilter.LONG).matches(item("A"), now))
    }

    @Test
    fun `the filters button sums up what's chosen`() {
        assertEquals("None", LibraryFilters().summary())
        assertEquals("Unwatched", LibraryFilters(watched = WatchedFilter.UNWATCHED).summary())
        assertEquals("Unwatched, Drama +1", LibraryFilters(watched = WatchedFilter.UNWATCHED, genre = "Drama", decade = 1990).summary())
    }

    @Test
    fun `one rating written two ways is one choice`() {
        val facets = LibraryFacets.of(
            listOf(item("A", ageRating = "au/MA15+"), item("B", ageRating = "MA 15+"), item("C", ageRating = "Not Rated"), item("D", ageRating = "G")),
        )
        assertEquals(listOf("G", "MA 15+"), facets.ageRatings)
        val filter = LibraryFilters(ageRating = "MA 15+")
        assertTrue(filter.matches(item("A", ageRating = "au/MA15+"), now))
        assertTrue(filter.matches(item("B", ageRating = "MA15+"), now))
        assertFalse(filter.matches(item("D", ageRating = "G"), now))
    }

    @Test
    fun `a remembered rating written the old way still filters`() {
        assertTrue(LibraryFilters(ageRating = "au/MA15+").matches(item("A", ageRating = "MA 15+"), now))
    }

    @Test
    fun `a remembered rating that no longer reads filters nothing`() {
        assertTrue(LibraryFilters(ageRating = "Not Rated").matches(item("A", ageRating = "PG"), now))
    }

    @Test
    fun `a rating the reader does not know is one choice however its case is written`() {
        val items = listOf(item("A", ageRating = "Kids"), item("B", ageRating = "kids"))
        assertEquals(1, LibraryFacets.of(items).ageRatings.size)
        val filter = LibraryFilters(ageRating = LibraryFacets.of(items).ageRatings.first())
        assertTrue(items.all { filter.matches(it, now) })
    }

    @Test
    fun `facets offer only what the library has`() {
        val facets = LibraryFacets.of(
            listOf(
                item("A", resolution = "2160p", ageRating = "M", addedDaysAgo = 1, durationMs = 6_000_000),
                item("B", resolution = "1080p", ageRating = "M"),
                item("C", ageRating = "PG"),
                item("S", MediaType.SHOW, status = "ended"),
            ),
        )
        // Youngest audience first, not most common first.
        assertEquals(listOf("PG", "M"), facets.ageRatings)
        assertEquals(listOf(QualityFilter.UHD, QualityFilter.FHD), facets.qualities)
        assertTrue(facets.added)
        assertTrue(facets.status)
        assertTrue(facets.length)
        assertFalse(LibraryFacets.of(listOf(item("Z"))).length)
    }

    @Test
    fun `each sort names its direction, and choosing it again reverses it`() {
        assertEquals("A–Z", SortChoice(LibrarySort.TITLE).label)
        assertEquals("Z–A", SortChoice(LibrarySort.TITLE, reversed = true).label)
        assertEquals("Newest first", SortChoice(LibrarySort.YEAR).label)
        assertEquals("Longest first", SortChoice(LibrarySort.RUNTIME).label)
        assertEquals(SortChoice(LibrarySort.YEAR, reversed = true), SortChoice(LibrarySort.YEAR).choose(LibrarySort.YEAR))
        assertEquals(SortChoice(LibrarySort.ADDED), SortChoice(LibrarySort.YEAR, reversed = true).choose(LibrarySort.ADDED))
        // Random has no direction: choosing it again shuffles again.
        assertEquals(SortChoice(LibrarySort.RANDOM), SortChoice(LibrarySort.RANDOM).choose(LibrarySort.RANDOM))
    }

    @Test
    fun `runtime and random sorts`() {
        val items = listOf(item("A", durationMs = 5_000), item("B", durationMs = 9_000), item("C"))
        assertEquals(listOf("B", "A", "C"), LibraryViewModel.sortItems(items, SortChoice(LibrarySort.RUNTIME)).map { it.title })
        assertEquals(listOf("A", "B", "C"), LibraryViewModel.sortItems(items, SortChoice(LibrarySort.RUNTIME, reversed = true)).map { it.title })
        val shuffled = LibraryViewModel.sortItems(items, SortChoice(LibrarySort.RANDOM), seed = 7)
        assertEquals(shuffled, LibraryViewModel.sortItems(items, SortChoice(LibrarySort.RANDOM), seed = 7))
        assertEquals(items.toSet(), shuffled.toSet())
        // Titles without the value stay last either way.
        assertEquals(listOf("A", "B", "C"), LibraryViewModel.sortItems(listOf(item("B", year = 2), item("A", year = 1), item("C")), SortChoice(LibrarySort.YEAR, reversed = true)).map { it.title })
    }

    @Test
    fun `each tab remembers its sort and filters`() {
        val memory = InMemorySortMemory()
        memory["MOVIE/all"] = SortChoice(LibrarySort.RATING, reversed = true)
        assertEquals(SortChoice(LibrarySort.RATING, reversed = true), memory["MOVIE/all"])
        assertEquals(SortChoice(LibrarySort.YEAR), memory["SHOW/all"])
        val filters = LibraryFilters(watched = WatchedFilter.IN_PROGRESS, genre = "Drama", quality = QualityFilter.HDR)
        assertEquals(filters, LibraryFilters.decode(filters.encode()))
        assertEquals(LibraryFilters(), LibraryFilters.decode("not json"))
    }
}
