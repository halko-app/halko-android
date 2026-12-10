// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.AgeRatings

/** What the age rating badge says and which look it takes. */
class AgeRatingBadgeTest {
    private fun read(raw: String, country: String? = null) = AgeRatings.read(raw, country)!!

    @Test
    fun `a screen reader hears the rating and no guess at whose it is`() {
        assertEquals("Rated MA 15+", ageRatingDescription(read("au/MA15+")))
        assertEquals("Rated FSK 16", ageRatingDescription(read("DE-16")))
        // A bare "18" could be British, German or Irish.
        assertEquals("Rated 18", ageRatingDescription(read("18", "US")))
    }

    @Test
    fun `a poster's caption keeps its room before the rating`() {
        assertTrue(ratingFits(captionWidth = 40, badgeWidth = 30, gap = 6, width = 76))
        assertFalse(ratingFits(captionWidth = 40, badgeWidth = 31, gap = 6, width = 76))
        assertTrue("no caption to crowd out", ratingFits(captionWidth = 0, badgeWidth = 90, gap = 6, width = 76))
    }

    @Test
    fun `the boards Halko knows are filled and the rest are outlined`() {
        assertTrue(ageRatingFilled(read("PG", "AU")))
        assertTrue(ageRatingFilled(read("TV-14")))
        assertFalse(ageRatingFilled(read("DE-16")))
    }
}
