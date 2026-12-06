// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.CatalogDatabase

class PosterOverlaysTest {
    private fun item(vararg ratings: Rating) =
        MediaItem(MediaRef(SourceId("s"), "1"), MediaType.MOVIE, "Heat", ratings = ratings.toList())

    private val imdb = Rating(Rating.Source.IMDB, 8.3f)
    private val rt = Rating(Rating.Source.RT_CRITIC, 88f)
    private val tmdb = Rating(Rating.Source.TMDB, 7.9f)

    @Test
    fun `off shows nothing`() {
        assertNull(PosterOverlays(score = ScoreBadge.OFF).scoreFor(item(imdb)))
    }

    @Test
    fun `best shows the highest score, whatever its scale`() {
        assertEquals(rt, PosterOverlays(score = ScoreBadge.BEST).scoreFor(item(tmdb, rt, imdb)))
        assertEquals(listOf(rt), PosterOverlays().scoresFor(item(tmdb, rt, imdb)))
        assertEquals(tmdb, PosterOverlays(score = ScoreBadge.BEST).scoreFor(item(tmdb)))
    }

    @Test
    fun `equal scores go to the better known service`() {
        val tied = Rating(Rating.Source.TMDB, 8.3f)
        assertEquals(imdb, PosterOverlays().scoreFor(item(tied, imdb)))
    }

    @Test
    fun `one score by default, six posters across`() {
        assertEquals(ScoreBadge.BEST, PosterOverlays().score)
        assertEquals(6, PosterOverlays().postersPerRow)
    }

    @Test
    fun `settings saved before the new defaults move to them, other choices stay`() {
        assertEquals(ScoreBadge.BEST, ScoreBadge.fromEarlier("ALL"))
        assertEquals(ScoreBadge.OFF, ScoreBadge.fromEarlier("OFF"))
        assertEquals(ScoreBadge.TMDB, ScoreBadge.fromEarlier("TMDB"))
        assertNull(ScoreBadge.fromEarlier(null))
        assertEquals(6, PosterOverlays.perRowFromEarlier(7))
        assertEquals(9, PosterOverlays.perRowFromEarlier(9))
        assertNull(PosterOverlays.perRowFromEarlier(null))
    }

    @Test
    fun `a chosen source shows only that source`() {
        assertEquals(tmdb, PosterOverlays(score = ScoreBadge.TMDB).scoreFor(item(imdb, tmdb)))
        assertNull(PosterOverlays(score = ScoreBadge.RT_AUDIENCE).scoreFor(item(imdb, tmdb)))
    }

    @Test
    fun `ratings survive the catalogue round trip and bad parts are skipped`() {
        val encoded = CatalogDatabase.encodeRatings(listOf(imdb, rt))
        assertEquals(listOf(imdb, rt), CatalogDatabase.decodeRatings(encoded))
        assertEquals(listOf(imdb), CatalogDatabase.decodeRatings("IMDB=8.3|NOPE=1|RT_CRITIC=x|junk"))
        assertEquals(emptyList<Rating>(), CatalogDatabase.decodeRatings(null))
        assertNull(CatalogDatabase.encodeRatings(emptyList()))
    }
}
