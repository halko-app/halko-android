// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRatesTest {
    private val modes = listOf(1 to 60f, 2 to 59.94f, 3 to 50f, 4 to 24f, 5 to 23.976f)

    @Test
    fun exactRateWins() {
        assertEquals(5, FrameRates.pick(modes, 23.976f))
        assertEquals(4, FrameRates.pick(modes, 24f))
    }

    @Test
    fun fallsBackToTheLowestMultiple() {
        assertEquals(3, FrameRates.pick(modes, 25f)) // 50 Hz
        assertEquals(2, FrameRates.pick(modes, 29.97f)) // 59.94 Hz
    }

    @Test
    fun noModeWhenNothingFits() {
        assertNull(FrameRates.pick(listOf(1 to 60f), 23.976f))
    }
}

class FrameRatesExactBeforeNearTest {
    @Test
    fun exactMultipleBeatsNearSingle() {
        // 23.976 content: 47.952 Hz (exact 2x) beats 24 Hz (near 1x).
        assertEquals(2, FrameRates.pick(listOf(1 to 24f, 2 to 47.952f), 23.976f))
    }

    @Test
    fun nearMatchWhenNoExact() {
        assertEquals(1, FrameRates.pick(listOf(1 to 24f, 2 to 60f), 23.976f))
    }
}
