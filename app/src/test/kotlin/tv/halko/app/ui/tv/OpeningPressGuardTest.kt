// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningPressGuardTest {
    /** Feeds OK events to a fresh guard and returns which of them it swallowed. */
    private fun swallowed(vararg events: Pair<Boolean, Int>): List<Boolean> {
        val guard = OpeningPressGuard()
        return events.map { (down, repeat) -> guard.swallow(isOk = true, isDown = down, repeatCount = repeat) }
    }

    private fun down(repeat: Int = 0) = true to repeat
    private val up = false to 0

    @Test fun releaseOfTheOpeningPressIsSwallowed() {
        // The menu opened on the press's first repeat, so all it sees is the release.
        assertEquals(listOf(true), swallowed(up))
    }

    @Test fun repeatsAfterTheMenuOpensStillBelongToTheOpeningPress() {
        // Held on past the long press: the remote keeps repeating, then lets go. None of it may choose an entry.
        assertEquals(listOf(true, true, true, true), swallowed(down(2), down(3), down(4), up))
    }

    @Test fun aFreshPressAfterwardsGoesThrough() {
        assertEquals(listOf(true, true, false, false), swallowed(down(5), up, down(0), up))
    }

    @Test fun aFreshPressAfterTheReleaseIsNotHeldUp() {
        val guard = OpeningPressGuard()
        assertTrue(guard.swallow(isOk = true, isDown = false, repeatCount = 0))
        assertFalse(guard.swallow(isOk = true, isDown = true, repeatCount = 0))
        assertFalse(guard.swallow(isOk = true, isDown = false, repeatCount = 0))
    }

    @Test fun otherKeysPassUntouched() {
        val guard = OpeningPressGuard()
        assertFalse(guard.swallow(isOk = false, isDown = true, repeatCount = 0))
        assertFalse(guard.swallow(isOk = false, isDown = false, repeatCount = 0))
        // Moving around doesn't end the opening press: its release is still to come.
        assertTrue(guard.swallow(isOk = true, isDown = false, repeatCount = 0))
    }
}
