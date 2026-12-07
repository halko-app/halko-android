// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveriesTest {

    @Test
    fun `errors close together use up the recoveries`() {
        val recoveries = Recoveries(max = 3, resetAfterMs = 60_000)
        repeat(3) {
            assertTrue(recoveries.take())
            recoveries.played(10_000)
        }
        assertFalse(recoveries.take())
    }

    @Test
    fun `a stretch of good playback gives the recoveries back`() {
        val recoveries = Recoveries(max = 3, resetAfterMs = 60_000)
        repeat(3) { assertTrue(recoveries.take()) }
        recoveries.played(30_000)
        assertFalse(recoveries.take())
        recoveries.played(30_000)
        assertTrue(recoveries.take())
    }

    @Test
    fun `playing time before an error doesn't count towards the next reset`() {
        val recoveries = Recoveries(max = 1, resetAfterMs = 60_000)
        recoveries.played(50_000)
        assertTrue(recoveries.take())
        recoveries.played(20_000)
        assertFalse(recoveries.take())
    }

    @Test
    fun `a reset gives them all back`() {
        val recoveries = Recoveries(max = 1, resetAfterMs = 60_000)
        assertTrue(recoveries.take())
        recoveries.reset()
        assertTrue(recoveries.take())
    }
}
