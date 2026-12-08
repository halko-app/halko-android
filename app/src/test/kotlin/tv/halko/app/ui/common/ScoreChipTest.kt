// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Rating

class ScoreChipTest {
    @Test
    fun `every service has a short plain-text label, each different`() {
        val labels = Rating.Source.entries.map { scoreChipLook(it).label }
        assertEquals(labels.size, labels.distinct().size)
        labels.forEach { label ->
            assertTrue(label, label.length <= 6)
            assertTrue(label, label.all { it.code < 0x2000 })
        }
        assertEquals("RT", scoreChipLook(Rating.Source.RT_CRITIC).label)
        assertEquals("RT Aud", scoreChipLook(Rating.Source.RT_AUDIENCE).label)
    }

    @Test
    fun `the two Rotten Tomatoes scores share the service's colour`() {
        assertEquals(scoreChipLook(Rating.Source.RT_CRITIC).container, scoreChipLook(Rating.Source.RT_AUDIENCE).container)
    }

    @Test
    fun `the label reads on its colour at 4_5 to 1 or better`() {
        Rating.Source.entries.forEach { source ->
            val look = scoreChipLook(source)
            val a = look.container.luminance()
            val b = look.content.luminance()
            val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
            assertTrue("$source: $contrast", contrast >= 4.5f)
        }
    }

    @Test
    fun `a screen reader hears the service and the score`() {
        assertEquals("Rotten Tomatoes critics 85%", scoreDescription(Rating(Rating.Source.RT_CRITIC, 85f)))
        assertEquals("Rotten Tomatoes audience 40%", scoreDescription(Rating(Rating.Source.RT_AUDIENCE, 40f)))
        assertEquals("IMDb 7.1", scoreDescription(Rating(Rating.Source.IMDB, 7.1f)))
    }
}
