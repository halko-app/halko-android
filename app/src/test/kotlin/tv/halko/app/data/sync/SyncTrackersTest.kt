// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity

class SyncTrackersTest {

    private val film = SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1"))
    private val sameFilmOnAServer = SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1", tmdb = 11))
    private val hour = 60 * 60_000L

    @Test
    fun aPlayCopiedOntoAServerGoesOutWithItsRealDate() {
        val echoes = listOf(SyncEcho.of(SyncEntry(film, 1_000), markedAt = 100 * hour))
        val restored = SyncEchoes.restore(listOf(SyncEntry(sameFilmOnAServer, 100 * hour + 5_000)), echoes)
        assertEquals(1_000L, restored.single().watchedAtEpochMs)
    }

    @Test
    fun aLaterRewatchKeepsItsOwnDate() {
        val echoes = listOf(SyncEcho.of(SyncEntry(film, 1_000), markedAt = 100 * hour))
        val rewatch = SyncEntry(sameFilmOnAServer, 103 * hour)
        assertEquals(rewatch, SyncEchoes.restore(listOf(rewatch), echoes).single())
    }

    @Test
    fun oldEchoesAreForgotten() {
        val day = 24 * hour
        val old = SyncEcho.of(SyncEntry(film, 0), markedAt = 0)
        val fresh = SyncEcho.of(SyncEntry(film, 0), markedAt = 50 * day)
        assertEquals(listOf(fresh), SyncEchoes.remember(listOf(old), listOf(fresh), now = 50 * day))
    }

    @Test
    fun dueWhenAnyConnectedServiceIs() {
        assertFalse(SyncSettings(intervalHours = 1).due(10 * hour))
        val mdblist = SyncSettings(apiKey = "k", lastSyncEpochMs = 10 * hour, intervalHours = 1)
        assertFalse(mdblist.due(10 * hour))
        val both = mdblist.copy(trackers = mapOf(Tracker.TRAKT to TrackerState(signedIn = true, account = "v")))
        assertTrue(both.due(10 * hour))
        // A service whose watched history is off doesn't make a sync due.
        val off = both.copy(services = mapOf(Tracker.TRAKT.id to ServiceSync(direction = SyncDirection.OFF)))
        assertFalse(off.due(10 * hour))
        assertEquals(listOf("MDBList" to null, "Trakt" to "v"), both.accounts)
        assertTrue(SyncSettings(trackers = both.trackers).connected)
        assertFalse(SyncSettings(trackers = mapOf(Tracker.SIMKL to TrackerState())).connected)
    }

    @Test
    fun onlyTheServiceThatIsDueIsDue() {
        val traktFailing = SyncSettings(
            apiKey = "k",
            lastSyncEpochMs = 10 * hour,
            intervalHours = 1,
            trackers = mapOf(Tracker.TRAKT to TrackerState(signedIn = true, lastSyncEpochMs = 2 * hour)),
        )
        assertTrue(traktFailing.isDue(Tracker.TRAKT.id, 10 * hour))
        assertFalse(traktFailing.isDue(SyncServiceIds.MDBLIST, 10 * hour))
        assertFalse("not signed in", traktFailing.isDue(Tracker.SIMKL.id, 10 * hour))
        assertTrue(traktFailing.isDue(SyncServiceIds.MDBLIST, 12 * hour))
        val off = traktFailing.copy(services = mapOf(Tracker.TRAKT.id to ServiceSync(direction = SyncDirection.OFF)))
        assertFalse(off.isDue(Tracker.TRAKT.id, 10 * hour))
    }

    @Test
    fun aServiceWithoutItsOwnChoicesFollowsTheSharedOnes() {
        val s = SyncSettings(
            policy = tv.halko.app.core.model.SyncConflictPolicy.SERVER_WINS,
            scrobble = false,
            services = mapOf("simkl" to ServiceSync(direction = SyncDirection.RECEIVE, watchlist = false, scrobble = true)),
        )
        assertEquals(ServiceSync(SyncDirection.SEND, watchlist = true, scrobble = false), s.options("trakt"))
        assertEquals(ServiceSync(SyncDirection.RECEIVE, watchlist = false, scrobble = true), s.options("simkl"))
        assertTrue(SyncDirection.TWO_WAY.pushes && SyncDirection.TWO_WAY.pulls)
        assertFalse(SyncDirection.RECEIVE.pushes)
    }
}
