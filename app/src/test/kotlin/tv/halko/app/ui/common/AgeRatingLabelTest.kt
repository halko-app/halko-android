// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgeRatingLabelTest {
    @Test fun `a rating is shown the way its board writes it`() {
        assertEquals("MA 15+", displayRating("au/MA15+"))
        assertEquals("MA 15+", displayRating("MA15+"))
        assertEquals("R 18+", displayRating("au/R18+"))
        assertEquals("TV-MA", displayRating("TV-MA"))
        assertEquals("PG-13", displayRating("us/PG-13"))
        assertEquals("15", displayRating("gb/15"))
    }

    @Test fun `no rating shows nothing`() {
        assertNull(displayRating(null))
        assertNull(displayRating(""))
        assertNull(displayRating("Not Rated"))
        assertNull(displayRating("NR"))
        assertNull(displayRating("Unrated"))
    }

    @Test fun `a rating from a board without a badge shows its own text`() {
        assertEquals("FSK 16", displayRating("DE-16"))
        assertEquals("16+", displayRating("-16"))
    }
}
