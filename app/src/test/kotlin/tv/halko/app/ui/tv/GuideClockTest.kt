// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt
package tv.halko.app.ui.tv


import org.junit.Assert.assertEquals
import org.junit.Test

class GuideClockTest {
    private val half = 30 * 60_000L

    @Test fun `a guide left at now moves on with the clock`() {
        assertEquals(5 * half, followClock(viewStart = 4 * half, oldNowStart = 4 * half, newNowStart = 5 * half))
    }

    @Test fun `a guide scrolled away from now stays where the viewer put it`() {
        assertEquals(2 * half, followClock(viewStart = 2 * half, oldNowStart = 4 * half, newNowStart = 5 * half))
        assertEquals(8 * half, followClock(viewStart = 8 * half, oldNowStart = 4 * half, newNowStart = 5 * half))
    }

    @Test fun `nothing moves within the same half hour`() {
        assertEquals(4 * half, followClock(viewStart = 4 * half, oldNowStart = 4 * half, newNowStart = 4 * half))
    }
}
