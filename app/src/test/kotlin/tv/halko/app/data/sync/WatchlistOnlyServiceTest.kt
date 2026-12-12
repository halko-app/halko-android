// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.ui.common.QrEncoder

/** A service with a watchlist and no watched history (TMDB). */
class WatchlistOnlyServiceTest {
    private val tmdb = SyncSettings(trackers = mapOf(Tracker.TMDB to TrackerState(builtInClientId = "key", signedIn = true, lastSyncEpochMs = 5)))

    @Test
    fun neverMakesASyncDue() {
        assertFalse(tmdb.due(Long.MAX_VALUE / 2))
        assertTrue(tmdb.connected)
        assertFalse(tmdb.tracksWatched)
        assertNull(tmdb.latestSyncEpochMs)
    }

    @Test
    fun sendsNoHistoryWhateverIsSaved() {
        val saved = tmdb.copy(services = mapOf("tmdb" to ServiceSync(direction = SyncDirection.TWO_WAY, scrobble = true)))
        assertEquals(SyncDirection.OFF, saved.options("tmdb").direction)
        assertEquals(false, saved.options("tmdb").scrobble)
        assertTrue(saved.options("tmdb").watchlist)
    }

    @Test
    fun theOthersAreAsTheyWere() {
        val trakt = tmdb.copy(trackers = tmdb.trackers + (Tracker.TRAKT to TrackerState(ownClientId = "id", signedIn = true)))
        assertTrue(trakt.due(1))
        assertTrue(trakt.tracksWatched)
        assertEquals(SyncDirection.TWO_WAY, trakt.options("trakt").direction)
    }

    @Test
    fun theApprovalPageFitsInACodeToScan() {
        QrEncoder.encode("https://www.themoviedb.org/authenticate/6bc047b88f669d1fb86574f06381005d93d3517a")
    }
}
