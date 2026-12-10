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
    fun `a screen reader hears the rating and whose it is`() {
        assertEquals("Rated MA 15+, Australia", ageRatingDescription(read("au/MA15+")))
        assertEquals("Rated 12A, United Kingdom", ageRatingDescription(read("12A")))
        assertEquals("Rated TV-MA, United States, television", ageRatingDescription(read("TV-MA")))
    }

    @Test
    fun `a rating from any other board is read as it stands`() {
        assertEquals("Rated FSK 16", ageRatingDescription(read("DE-16")))
    }

    @Test
    fun `the boards Halko knows are filled and the rest are outlined`() {
        assertTrue(ageRatingFilled(read("PG", "AU")))
        assertTrue(ageRatingFilled(read("TV-14")))
        assertFalse(ageRatingFilled(read("DE-16")))
    }
}
