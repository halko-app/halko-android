// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With large system text a settings value moves under its title, so the title keeps the row's width. */
class ValueBelowTitleTest {
    @Test
    fun `values stay beside the title up to the usual text sizes`() {
        listOf(0.85f, 1.0f, 1.15f, 1.3f).forEach { scale -> assertFalse("at $scale", valueBelowTitle(scale, "7 shown · choose and reorder")) }
    }

    @Test
    fun `values go under the title with large text`() {
        listOf(1.5f, 1.8f, 2.0f).forEach { scale -> assertTrue("at $scale", valueBelowTitle(scale, "Lists from MDBList, Trakt and TMDB  ›")) }
    }

    @Test
    fun `a row with no value keeps nothing under its title`() {
        assertFalse(valueBelowTitle(2.0f, ""))
    }
}
