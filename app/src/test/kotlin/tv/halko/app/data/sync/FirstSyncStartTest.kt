// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstSyncStartTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_800_000_000_000L

    @Test
    fun aFirstAttemptLooksBackAsFarAsChosen() {
        assertEquals(FirstStart(now - 30 * day, now, 30), FirstSyncStart.startFor(emptyMap(), "trakt", now, 30))
        assertEquals(0L, FirstSyncStart.startFor(emptyMap(), "trakt", now, 0).from)
    }

    @Test
    fun aRetryStartsWhereTheFailedAttemptDid() {
        val first = FirstSyncStart.startFor(emptyMap(), "trakt", now, 30)
        val retry = FirstSyncStart.startFor(mapOf("trakt" to first), "trakt", now + day, 30)
        assertEquals(first, retry)
    }

    @Test
    fun eachServiceHasItsOwn() {
        val first = FirstSyncStart.startFor(emptyMap(), "trakt", now, 30)
        assertEquals(now + day - 30 * day, FirstSyncStart.startFor(mapOf("trakt" to first), "simkl", now + day, 30).from)
    }

    @Test
    fun aChangedLookBackOrAnOldStartIsWorkedOutAgain() {
        val first = FirstSyncStart.startFor(emptyMap(), "trakt", now, 30)
        assertEquals(now - 90 * day, FirstSyncStart.startFor(mapOf("trakt" to first), "trakt", now, 90).from)
        val later = now + FirstSyncStart.KEPT_MS
        assertEquals(later - 30 * day, FirstSyncStart.startFor(mapOf("trakt" to first), "trakt", later, 30).from)
    }
}
