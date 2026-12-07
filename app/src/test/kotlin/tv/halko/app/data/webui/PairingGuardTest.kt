// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingGuardTest {
    private var clock = 1_000_000L
    private val guard = PairingGuard(now = { clock }, maxFailures = 3, firstLockMs = 60_000L, longestLockMs = 200_000L)

    private fun fail(times: Int) = (1..times).map { guard.failed() }

    @Test fun aFewWrongCodesAreAllowed() {
        assertEquals(listOf(false, false), fail(2))
        assertEquals(0L, guard.waitMs())
    }

    @Test fun aRunOfWrongCodesClosesPairingForEveryone() {
        assertEquals(listOf(false, false, true), fail(3))
        assertEquals(60_000L, guard.waitMs())
        clock += 60_000L
        assertEquals(0L, guard.waitMs())
    }

    @Test fun eachLockIsLongerUpToTheLongest() {
        fail(3)
        clock += 60_000L
        fail(3)
        assertEquals(120_000L, guard.waitMs())
        clock += 120_000L
        fail(3)
        assertEquals(200_000L, guard.waitMs())
    }

    @Test fun aRightCodeStartsAgain() {
        fail(3)
        clock += 60_000L
        guard.succeeded()
        assertFalse(fail(2).any { it })
        assertTrue(guard.failed())
        assertEquals(60_000L, guard.waitMs())
    }
}
