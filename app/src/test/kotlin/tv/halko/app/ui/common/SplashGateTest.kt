// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashGateTest {

    @Test
    fun aTvNeverHoldsTheFirstFrame() {
        // Not while Home is loading, not at the start, not for a long time: a window that has not drawn cannot take focus.
        for (since in listOf(0L, 1_000L, 12_000L, 600_000L)) {
            assertFalse(SplashGate.holdsFirstFrame(television = true, ready = false, sinceCreatedMs = since))
            assertFalse(SplashGate.holdsFirstFrame(television = true, ready = true, sinceCreatedMs = since))
        }
    }

    @Test
    fun aPhoneHoldsUntilTheGateIsReleased() {
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = false, sinceCreatedMs = 0))
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = false, sinceCreatedMs = 60_000))
    }

    @Test
    fun aPhoneHoldsForTheMinimumLessTheFade() {
        val minimum = SplashGate.MIN_SHOW_MS - 500
        assertTrue(SplashGate.holdsFirstFrame(television = false, ready = true, sinceCreatedMs = minimum - 1))
        assertFalse(SplashGate.holdsFirstFrame(television = false, ready = true, sinceCreatedMs = minimum))
    }
}
