// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.CatalogManager

class LibraryFiltersTest {

    private fun item(
        title: String,
        year: Int? = null,
        genres: List<String> = emptyList(),
        rating: Double? = null,
        watched: Boolean = false,
        source: String = "a",
        imdb: String? = null,
    ) = MediaItem(
        ref = MediaRef(SourceId(source), title),
        type = MediaType.MOVIE,
        title = title,
        year = year,
        genres = genres,
        rating = rating,
        watchState = WatchState(watched = watched),
        externalIds = ExternalIds(imdb = imdb),
    )

    @Test
    fun `empty filters match everything`() {
        assertTrue(LibraryFilters().matches(item("X")))
        assertFalse(LibraryFilters().any)
    }

    @Test
    fun `genre matches ignoring case`() {
        val f = LibraryFilters(genre = "sci-fi")
        assertTrue(f.matches(item("A", genres = listOf("Drama", "Sci-Fi"))))
        assertFalse(f.matches(item("B", genres = listOf("Drama"))))
    }

    @Test
    fun `decade and rating filters`() {
        assertTrue(LibraryFilters(decade = 1990).matches(item("A", year = 1999)))
        assertFalse(LibraryFilters(decade = 1990).matches(item("A", year = 2000)))
        assertFalse(LibraryFilters(decade = 1990).matches(item("A")))
        assertTrue(LibraryFilters(minRating = 7).matches(item("A", rating = 7.0)))
        assertFalse(LibraryFilters(minRating = 7).matches(item("A", rating = 6.9)))
        assertFalse(LibraryFilters(minRating = 7).matches(item("A")))
    }

    @Test
    fun `unwatched filter`() {
        assertFalse(LibraryFilters(watched = WatchedFilter.UNWATCHED).matches(item("A", watched = true)))
        assertTrue(LibraryFilters(watched = WatchedFilter.UNWATCHED).matches(item("A")))
    }

    @Test
    fun `facets merge genre spellings and order decades newest first`() {
        val facets = LibraryFacets.of(
            listOf(
                item("A", 1985, listOf("Sci-Fi", "Drama")),
                item("B", 2004, listOf("Sci-Fi")),
                item("C", 2011, listOf("sci-fi"), rating = 8.0),
            ),
        )
        assertEquals(listOf("Sci-Fi", "Drama"), facets.genres)
        assertEquals(listOf(2010, 2000, 1980), facets.decades)
        assertTrue(facets.rated)
    }

    @Test
    fun `jump letters skip articles and bucket symbols`() {
        assertEquals('M', JumpLetters.of("The Matrix"))
        assertEquals('#', JumpLetters.of("12 Angry Men"))
        assertEquals('A', JumpLetters.of("an Affair"))
    }

    @Test
    fun `jump index finds first title at or after the letter`() {
        val items = listOf(item("10 Things"), item("Alien"), item("The Batman"), item("Dune"))
        assertEquals(0, JumpLetters.indexOf(items, '#'))
        assertEquals(2, JumpLetters.indexOf(items, 'B'))
        assertEquals(3, JumpLetters.indexOf(items, 'C')) // no C: lands on D
        assertEquals(3, JumpLetters.indexOf(items, 'Z')) // past the end: last item
        assertNull(JumpLetters.indexOf(emptyList(), 'A'))
    }

    @Test
    fun `merged card combines copies`() {
        val merged = CatalogManager.merge(
            listOf(
                item("Heat", 1995, listOf("Crime"), rating = 7.5, source = "a", imdb = "tt0113277"),
                item("Heat", 1995, listOf("Thriller", "crime"), rating = 8.3, watched = true, source = "b", imdb = "tt0113277"),
            ),
        ).single()
        val card = LibraryViewModel.combined(merged)
        assertEquals(listOf("Crime", "Thriller"), card.genres)
        assertEquals(8.3, card.rating!!, 0.0)
        assertTrue(card.watchState.watched)
    }

    @Test
    fun `rating sort puts unrated last`() {
        val sorted = LibraryViewModel.sortItems(listOf(item("A"), item("B", rating = 6.0), item("C", rating = 9.0)), SortChoice(LibrarySort.RATING))
        assertEquals(listOf("C", "B", "A"), sorted.map { it.title })
    }
}
