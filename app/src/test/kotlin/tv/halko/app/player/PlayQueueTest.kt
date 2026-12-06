// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.ui.tv.starsLabel

class PlayQueueTest {
    private val s = SourceId("s")
    private val a = MediaRef(s, "a")
    private val b = MediaRef(s, "b")
    private val c = MediaRef(s, "c")

    @After
    fun tearDown() = PlayQueue.clear()

    @Test
    fun followsItsOrderAndEnds() {
        PlayQueue.start(listOf(b, a, c))
        assertEquals(a, PlayQueue.after(b))
        assertEquals(c, PlayQueue.after(a))
        assertNull(PlayQueue.after(c))
        assertEquals(b, PlayQueue.before(a))
        assertNull(PlayQueue.before(b))
    }

    @Test
    fun titlesOutsideTheQueueAreLeftAlone() {
        PlayQueue.start(listOf(a, b))
        assertFalse(c in PlayQueue)
        assertNull(PlayQueue.after(c))
        PlayQueue.clear()
        assertFalse(a in PlayQueue)
        assertTrue(PlayQueue.after(a) == null)
    }

    @Test
    fun ratingsReadAsStars() {
        assertEquals("½ star", starsLabel(1))
        assertEquals("1 star", starsLabel(2))
        assertEquals("3½ stars", starsLabel(7))
        assertEquals("5 stars", starsLabel(10))
    }
}
