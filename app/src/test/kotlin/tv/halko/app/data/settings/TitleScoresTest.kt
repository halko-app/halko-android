// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.Rating

class TitleScoresTest {
    private val all = listOf(
        Rating(Rating.Source.TMDB, 7.7f),
        Rating(Rating.Source.IMDB, 7.3f),
        Rating(Rating.Source.RT_CRITIC, 92f),
        Rating(Rating.Source.METACRITIC, 70f),
        Rating(Rating.Source.RT_AUDIENCE, 85f),
        Rating(Rating.Source.TRAKT, 80f),
    )

    @Test
    fun `a title page shows IMDb and both Rotten Tomatoes scores by default, in the order they came`() {
        val shown = PosterOverlays().titlePageScores(all).map { it.source }
        assertEquals(listOf(Rating.Source.IMDB, Rating.Source.RT_CRITIC, Rating.Source.RT_AUDIENCE), shown)
    }

    @Test
    fun `turning a score on adds it`() {
        val o = PosterOverlays(titleScores = PosterOverlays.DEFAULT_TITLE_SCORES + Rating.Source.TMDB)
        assertEquals(4, o.titlePageScores(all).size)
    }

    @Test
    fun `the choice survives saving, including none at all`() {
        val chosen = setOf(Rating.Source.TRAKT, Rating.Source.IMDB)
        assertEquals(chosen, PosterOverlays.decodeScores(PosterOverlays.encodeScores(chosen)))
        assertEquals(emptySet<Rating.Source>(), PosterOverlays.decodeScores(PosterOverlays.encodeScores(emptySet())))
        assertNull(PosterOverlays.decodeScores(null))
    }

    @Test
    fun `an unknown saved name is skipped`() {
        assertEquals(setOf(Rating.Source.IMDB), PosterOverlays.decodeScores("IMDB,GONE"))
    }
}
