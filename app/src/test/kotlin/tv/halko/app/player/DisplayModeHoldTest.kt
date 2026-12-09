// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayModeHoldTest {
    private val queued = mutableListOf<Runnable>()
    private val hold = DisplayModeHold(later = { queued += it }, cancel = { queued -= it })
    private val restored = mutableListOf<Int>()

    private fun runQueued() = queued.toList().also { queued.clear() }.forEach { it.run() }

    @Test
    fun `leaving playback puts the earlier mode back`() {
        hold.open(current = 0)
        hold.close { restored += it }
        runQueued()
        assertEquals(listOf(0), restored)
    }

    @Test
    fun `the next episode's screen keeps the mode`() {
        hold.open(current = 0)
        // The episode's screen switched the window to mode 7; the next screen opens before the old one closes.
        hold.open(current = 7)
        hold.close { restored += it }
        runQueued()
        assertTrue(restored.isEmpty())
        hold.close { restored += it }
        runQueued()
        assertEquals(listOf(0), restored)
    }

    @Test
    fun `a screen that opens just after the last one closed keeps the mode`() {
        hold.open(current = 0)
        hold.close { restored += it }
        hold.open(current = 7)
        runQueued()
        assertTrue(restored.isEmpty())
        hold.close { restored += it }
        runQueued()
        assertEquals(listOf(0), restored)
    }

    @Test
    fun `a later playback remembers the mode it found`() {
        hold.open(current = 0)
        hold.close { restored += it }
        runQueued()
        hold.open(current = 3)
        hold.close { restored += it }
        runQueued()
        assertEquals(listOf(0, 3), restored)
    }

    @Test
    fun `an extra close does nothing`() {
        hold.close { restored += it }
        runQueued()
        assertTrue(restored.isEmpty())
    }
}
