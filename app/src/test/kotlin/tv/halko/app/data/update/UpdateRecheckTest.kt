// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A box that keeps Halko running for days still hears of an update, but is never checked more than once a day. */
class UpdateRecheckTest {
    private val hour = 60 * 60_000L

    @Test
    fun comingToTheFrontChecksAgainOnceADayHasPassed() {
        assertTrue(Updater.recheckDue(lastCheckAt = 0, now = 25 * hour))
        assertTrue(Updater.recheckDue(lastCheckAt = 0, now = 24 * hour))
    }

    @Test
    fun neverMoreOftenThanOnceADay() {
        assertFalse(Updater.recheckDue(lastCheckAt = 0, now = 23 * hour))
        assertFalse(Updater.recheckDue(lastCheckAt = 10 * hour, now = 10 * hour))
    }

    @Test
    fun theStartUpCheckIsLeftToRunFirst() {
        assertFalse(Updater.recheckDue(lastCheckAt = null, now = 100 * hour))
    }
}
