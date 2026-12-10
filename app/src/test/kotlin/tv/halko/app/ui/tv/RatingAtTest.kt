// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

/** A click on the rating's stars: each half star is a tenth of the width. */
class RatingAtTest {
    @Test
    fun `the left half of a star is its half, the right half the whole`() {
        assertEquals(1, ratingAt(5f, 100f))
        assertEquals(2, ratingAt(15f, 100f))
        assertEquals(7, ratingAt(62f, 100f))
        assertEquals(10, ratingAt(95f, 100f))
    }

    @Test
    fun `the edges stay inside one to ten`() {
        assertEquals(1, ratingAt(-3f, 100f))
        assertEquals(10, ratingAt(100f, 100f))
        assertEquals(1, ratingAt(10f, 0f))
    }
}
