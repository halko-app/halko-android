// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockJumpsTest {

    @Test
    fun `normal playback is trusted as it is`() {
        val clock = ClockJumps()
        var position = 1_725_000L
        for (second in 0..600) {
            clock.sample(nowMs = second * 1_000L, positionMs = position, speed = 1f)
            position += 1_000
        }
        assertFalse(clock.jumped)
        assertEquals(position, clock.trusted(position))
    }

    @Test
    fun `a position that runs far ahead of the time played is a jump`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 1_725_000, speed = 1f)
        clock.sample(nowMs = 500, positionMs = 1_725_500, speed = 1f)
        // The stream's clock leaps about four minutes in half a second.
        clock.sample(nowMs = 1_000, positionMs = 1_971_000, speed = 1f)
        assertTrue(clock.jumped)
        // Where the viewer had really got to: the leap is taken off.
        assertEquals(1_726_000L, clock.trusted(1_971_000))
        // Playback after the leap still counts.
        clock.sample(nowMs = 11_000, positionMs = 1_981_000, speed = 1f)
        assertEquals(1_736_000L, clock.trusted(1_981_000))
    }

    @Test
    fun `jumps add up, including one found only when the gap between samples is long`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 0, speed = 1f)
        clock.sample(nowMs = 10_000, positionMs = 10_000 + 330_000, speed = 1f)
        clock.sample(nowMs = 20_000, positionMs = 20_000 + 660_000, speed = 1f)
        assertEquals(20_000L, clock.trusted(20_000 + 660_000))
    }

    @Test
    fun `a small skip is left alone`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 0, speed = 1f)
        clock.sample(nowMs = 1_000, positionMs = 20_000, speed = 1f)
        assertFalse(clock.jumped)
        assertEquals(20_000L, clock.trusted(20_000))
    }

    @Test
    fun `a faster playback speed is allowed for`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 0, speed = 2f)
        clock.sample(nowMs = 60_000, positionMs = 120_000, speed = 2f)
        assertFalse(clock.jumped)
    }

    @Test
    fun `a pause or a gap between samples is never a jump`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 50_000, speed = 1f)
        clock.sample(nowMs = 600_000, positionMs = 50_000, speed = 1f)
        clock.sample(nowMs = 600_500, positionMs = 50_500, speed = 1f)
        assertFalse(clock.jumped)
    }

    @Test
    fun `the viewer's own seek is not a jump and clears an earlier one`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 0, speed = 1f)
        clock.sample(nowMs = 1_000, positionMs = 300_000, speed = 1f)
        assertTrue(clock.jumped)
        clock.seeked()
        assertFalse(clock.jumped)
        clock.sample(nowMs = 2_000, positionMs = 900_000, speed = 1f)
        clock.sample(nowMs = 3_000, positionMs = 901_000, speed = 1f)
        assertFalse(clock.jumped)
        assertEquals(901_000L, clock.trusted(901_000))
    }

    @Test
    fun `a new baseline keeps the jump already found`() {
        val clock = ClockJumps()
        clock.sample(nowMs = 0, positionMs = 0, speed = 1f)
        clock.sample(nowMs = 1_000, positionMs = 300_000, speed = 1f)
        clock.rebase()
        clock.sample(nowMs = 5_000, positionMs = 304_000, speed = 1f)
        assertTrue(clock.jumped)
        assertEquals(5_000L, clock.trusted(304_000))
    }
}
