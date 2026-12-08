// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Rating

class DiscoverScoresTest {
    private val tmdb = Rating(Rating.Source.TMDB, 7.7f)

    @Test
    fun `MDBList's scores come first and TMDB's own stays when MDBList has none for it`() {
        val merged = mergedScores(listOf(tmdb), listOf(Rating(Rating.Source.IMDB, 7.3f), Rating(Rating.Source.RT_CRITIC, 92f)))
        assertEquals(listOf(Rating.Source.IMDB, Rating.Source.RT_CRITIC, Rating.Source.TMDB), merged.map { it.source })
    }

    @Test
    fun `MDBList's TMDB score wins over the page's own`() {
        val merged = mergedScores(listOf(tmdb), listOf(Rating(Rating.Source.TMDB, 7.9f)))
        assertEquals(listOf(7.9f), merged.map { it.value })
    }

    @Test
    fun `without MDBList the page keeps its own score`() {
        assertEquals(listOf(tmdb), mergedScores(listOf(tmdb), emptyList()))
    }
}
