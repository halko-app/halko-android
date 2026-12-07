// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFirstFocusTest {
    @Test
    fun `starts on the featured title when there is one`() {
        assertEquals(HomeFirstFocus.FEATURED, homeFirstFocus(hasFeatured = true, featuredPending = false, done = false))
    }

    @Test
    fun `waits while the featured titles are still being chosen`() {
        // The rows arrived first: focusing a card now would hand focus to the featured title moments later.
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = false, featuredPending = true, done = false))
    }

    @Test
    fun `then moves to the featured title once it arrives`() {
        val steps = listOf(
            homeFirstFocus(hasFeatured = false, featuredPending = true, done = false),
            homeFirstFocus(hasFeatured = true, featuredPending = false, done = false),
        )
        assertEquals(listOf(HomeFirstFocus.NONE, HomeFirstFocus.FEATURED), steps)
    }

    @Test
    fun `a card the system focused while Home waited does not stop the featured title`() {
        // Focus that Home didn't give and the viewer didn't move leaves done false.
        assertEquals(HomeFirstFocus.FEATURED, homeFirstFocus(hasFeatured = true, featuredPending = false, done = false))
    }

    @Test
    fun `starts on the first card when there is no featured title`() {
        assertEquals(HomeFirstFocus.FIRST_ROW, homeFirstFocus(hasFeatured = false, featuredPending = false, done = false))
    }

    @Test
    fun `never moves focus once given or once the viewer has pressed a key`() {
        // The viewer pressed a key before the featured title arrived: it is added above without moving focus.
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = true, featuredPending = false, done = true))
        assertEquals(HomeFirstFocus.NONE, homeFirstFocus(hasFeatured = false, featuredPending = false, done = true))
    }

    @Test
    fun `after a short wait it starts on the first card and keeps it when the featured title arrives`() {
        // The wait is over: the screen passes pending as false, so the first card is focused and marked done.
        val steps = listOf(
            homeFirstFocus(hasFeatured = false, featuredPending = false, done = false),
            homeFirstFocus(hasFeatured = true, featuredPending = false, done = true),
        )
        assertEquals(listOf(HomeFirstFocus.FIRST_ROW, HomeFirstFocus.NONE), steps)
        assertEquals(2_000L, FEATURED_FOCUS_WAIT_MS)
    }
}
