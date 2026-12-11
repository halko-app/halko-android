// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDueTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_000 * hour

    private fun due(last: Long, tried: Long = last, every: Long = 12 * hour, background: Boolean = false) =
        isDue(now, now - last, now - tried, every, background)

    @Test
    fun aPlaylistIsDueOnceItsTimeIsUp() {
        assertFalse(due(last = 11 * hour))
        assertTrue(due(last = 13 * hour))
    }

    @Test
    fun aFailedOneWaitsAnHour() {
        assertFalse(due(last = 13 * hour, tried = 15 * minute))
        assertTrue(due(last = 13 * hour, tried = 61 * minute))
    }

    @Test
    fun oneThatKeepsFailingWaitsLongerEachTimeUpToItsOwnInterval() {
        fun due(tried: Long, failures: Int) = isDue(now, 0, now - tried, 12 * hour, background = false, failures)
        assertTrue(due(tried = 61 * minute, failures = 1))
        assertFalse(due(tried = 3 * hour, failures = 3))
        assertTrue(due(tried = 5 * hour, failures = 3))
        assertTrue(due(tried = 13 * hour, failures = 50))
    }

    @Test
    fun theBackgroundJobMayComeEarly() {
        assertFalse(due(last = 48 * minute, every = hour))
        assertTrue(due(last = 48 * minute, every = hour, background = true))
        assertFalse(due(last = 30 * minute, every = hour, background = true))
        assertFalse(due(last = 10 * hour, background = true))
    }
}
