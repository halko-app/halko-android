// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.ui.theme.HalkoColors

class TitleColourTest {
    private fun item(vararg ratings: Rating) =
        MediaItem(MediaRef(SourceId("s"), "1"), MediaType.MOVIE, "Heat", ratings = ratings.toList())

    @Test
    fun `the highest score counts, whatever its scale`() {
        val ratings = arrayOf(Rating(Rating.Source.IMDB, 6.1f), Rating(Rating.Source.RT_AUDIENCE, 88f), Rating(Rating.Source.LETTERBOXD, 3.5f))
        assertEquals(8.8f, highestScore(item(*ratings))!!, 0.01f)
        assertEquals(9f, highestScore(item(Rating(Rating.Source.LETTERBOXD, 4.5f)))!!, 0.01f)
        assertNull(highestScore(item()))
    }

    @Test
    fun `six bands, each its own colour`() {
        val bands = listOf(0f to 4.9f, 5f to 5.9f, 6f to 6.7f, 6.8f to 7.4f, 7.5f to 8.4f, 8.5f to 10f)
        bands.forEach { (from, to) -> assertEquals("$from to $to", scoreTitleColour(from), scoreTitleColour(to)) }
        assertEquals(6, bands.map { scoreTitleColour(it.first) }.distinct().size)
        // A percentage lands in the same band as its score out of 10.
        assertEquals(scoreTitleColour(6.8f), scoreTitleColour(highestScore(item(Rating(Rating.Source.RT_CRITIC, 68f)))!!))
    }

    @Test
    fun `bands run from red to green`() {
        val lowest = scoreTitleColour(1f)
        val highest = scoreTitleColour(9f)
        assertTrue(lowest.red > lowest.green)
        assertTrue(highest.green > highest.red)
    }

    @Test
    fun `every colour reads clearly on the dark background`() {
        for (tenth in 0..100) {
            val contrast = (scoreTitleColour(tenth / 10f).luminance() + 0.05f) / (tv.halko.app.ui.theme.HalkoPalettes.default.Background.luminance() + 0.05f)
            assertTrue("score ${tenth / 10f}: $contrast", contrast >= 7f)
        }
    }

    @Test
    fun `every deep colour reads clearly on the light theme`() {
        val paper = tv.halko.app.ui.theme.HalkoPalettes.byId("paper")
        assertTrue(paper.isLight)
        for (tenth in 0..100) {
            val c = scoreTitleColour(tenth / 10f, light = true)
            for (bg in listOf(paper.Background, paper.Surface)) {
                val contrast = (bg.luminance() + 0.05f) / (c.luminance() + 0.05f)
                assertTrue("score ${tenth / 10f} on $bg: $contrast", contrast >= 4.5f)
            }
        }
        assertEquals(6, (0..100).map { scoreTitleColour(it / 10f, light = true) }.distinct().size)
    }

    @Test
    fun `on unless switched off, and plain without a score`() {
        val rated = item(Rating(Rating.Source.IMDB, 8f))
        assertEquals(scoreTitleColour(8f), PosterOverlays().titleColourFor(rated))
        assertNull(PosterOverlays(titleColours = false).titleColourFor(rated))
        assertNull(PosterOverlays().titleColourFor(item()))
    }
}
