// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFilterRowsTest {
    @Test
    fun `the panel shows only filters the library can use, each with its value`() {
        val state = LibraryUiState(
            filters = LibraryFilters(genre = "Drama"),
            facets = LibraryFacets(genres = listOf("Drama", "Comedy"), qualities = listOf(QualityFilter.UHD), length = true),
        )
        val rows = LibraryFilterRows.of(state)
        assertEquals(listOf("Watched", "Genre", "Quality", "Length"), rows.map { it.label })
        assertEquals(listOf("Any", "Drama", "Any", "Any"), rows.map { it.value })
        assertEquals(listOf("Any genre", "Drama", "Comedy"), rows[1].options.map { it.label })
        assertEquals(LibraryFilters(genre = "Comedy"), rows[1].options[2].filters)
        assertEquals(LibraryFilters(), rows[1].options[0].filters)
    }

    @Test
    fun `a filter already chosen stays offered even when the library no longer has it`() {
        val state = LibraryUiState(filters = LibraryFilters(decade = 1970))
        assertEquals("1970s", LibraryFilterRows.of(state).single { it.label == "Decade" }.value)
    }

    @Test
    fun `a tab browsed live offers only what its server can do`() {
        val state = LibraryUiState(canFilter = false, facets = LibraryFacets(genres = listOf("Drama")))
        val rows = LibraryFilterRows.of(state)
        assertEquals(listOf("Watched"), rows.map { it.label })
        assertEquals(listOf("Any", "Unwatched"), rows.single().options.map { it.label })
    }
}
