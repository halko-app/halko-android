// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFirstFocusTest {
    @Test
    fun `starts on the featured title when there is one`() {
        assertEquals(HomeFirstFocus.FEATURED, homeFirstFocus(hasFeatured = true, featuredPending = false, focusPlaced = false))
    }

    @Test
    fun `waits while the featured titles are still being chosen`() {
        // The rows arrived first: focusing a card now would hand focus to the featured title moments later.
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = false, featuredPending = true, focusPlaced = false))
    }

    @Test
    fun `then moves to the featured title once it arrives`() {
        val steps = listOf(
            homeFirstFocus(hasFeatured = false, featuredPending = true, focusPlaced = false),
            homeFirstFocus(hasFeatured = true, featuredPending = false, focusPlaced = false),
        )
        assertEquals(listOf(HomeFirstFocus.NONE, HomeFirstFocus.FEATURED), steps)
    }

    @Test
    fun `starts on the first card when there is no featured title`() {
        assertEquals(HomeFirstFocus.FIRST_ROW, homeFirstFocus(hasFeatured = false, featuredPending = false, focusPlaced = false))
    }

    @Test
    fun `never takes focus the viewer already has`() {
        // The viewer moved to a card before the featured title arrived: it is added above without moving focus.
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = true, featuredPending = false, focusPlaced = true))
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = false, featuredPending = false, focusPlaced = true))
    }
}
