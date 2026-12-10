// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillWatchingTest {
    /** One episode that started by itself: the count goes up, and its player opens. */
    private fun StillWatching.autoPlayed() {
        startedByItself()
        opened()
    }

    @Test
    fun `it asks once enough episodes have started by themselves in a row`() {
        val watch = StillWatching()
        watch.opened() // The viewer pressed Play.
        repeat(2) { watch.autoPlayed() }
        assertFalse(watch.asks(after = 3))
        watch.autoPlayed()
        assertTrue(watch.asks(after = 3))
    }

    @Test
    fun `off never asks`() {
        val watch = StillWatching()
        repeat(10) { watch.autoPlayed() }
        assertFalse(watch.asks(after = 0))
    }

    @Test
    fun `any press starts the count again`() {
        val watch = StillWatching()
        repeat(3) { watch.autoPlayed() }
        watch.viewerHere()
        assertFalse(watch.asks(after = 3))
        repeat(3) { watch.autoPlayed() }
        assertTrue(watch.asks(after = 3))
    }

    @Test
    fun `a player the viewer opened starts the count again`() {
        val watch = StillWatching()
        repeat(3) { watch.autoPlayed() }
        watch.opened() // From a title page, not by itself.
        assertFalse(watch.asks(after = 1))
    }

    @Test
    fun `the setting's choices start with never`() {
        assertEquals(0, StillWatching.CHOICES.first())
        assertEquals("Never", StillWatching.label(0))
        assertEquals("After 3 episodes in a row", StillWatching.label(3))
        assertEquals(StillWatching.CHOICES[1], StillWatching.next(0))
        assertEquals(0, StillWatching.next(StillWatching.CHOICES.last()))
    }
}
