// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class PlexConnectionsTest {

    private val localHttps = PlexConnection("https", "192.168.1.10", 32400, "https://local", local = true)
    private val localHttp = PlexConnection("http", "192.168.1.10", 32400, "http://local", local = true)
    private val remote = PlexConnection("https", "203.0.113.5", 32400, "https://remote")

    /** A probe that answers [ok] after [ms] for each address; one that never answers stands for the 4 s limit. */
    private fun probe(vararg answers: Triple<PlexConnection, Long, Boolean>): suspend (PlexConnection) -> Boolean = { c ->
        val (_, ms, ok) = answers.first { it.first == c }
        delay(ms)
        ok
    }

    @Test
    fun aPreferredAddressThatNeverAnswersDoesNotHoldBackOneThatDid() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, remote),
            probe(Triple(localHttps, 4_000, false), Triple(remote, 1_200, true)),
        )
        assertEquals(remote, picked)
        // The remote answered at 1.2 s; the local one gets the grace period after that, not its full 4 s.
        assertEquals(1_200L + PlexConnections.GRACE_MS, currentTime)
    }

    @Test
    fun aPreferredAddressThatAnswersWithinTheGraceStillWins() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, remote),
            probe(Triple(localHttps, 1_400, true), Triple(remote, 1_000, true)),
        )
        assertEquals(localHttps, picked)
        assertEquals(1_400L, currentTime)
    }

    @Test
    fun theBestAddressAnsweringFirstIsTakenAtOnce() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(remote, localHttp, localHttps),
            probe(Triple(localHttps, 100, true), Triple(localHttp, 50, true), Triple(remote, 3_000, true)),
        )
        assertEquals(localHttps, picked)
        assertEquals(100L, currentTime)
    }

    @Test
    fun plainHttpAnsweringFirstNeverTakesThePlaceOfASlowerHttpsAddress() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, localHttp),
            probe(Triple(localHttps, 2_000, true), Triple(localHttp, 50, true)),
        )
        assertEquals(localHttps, picked)
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun plainHttpIsStillUsedOnceHttpsHasFailed() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, localHttp),
            probe(Triple(localHttps, 4_000, false), Triple(localHttp, 50, true)),
        )
        assertEquals(localHttp, picked)
    }

    @Test
    fun aRelayNeverTakesThePlaceOfASlowerDirectAddress() = runTest {
        val relay = PlexConnection("https", "198.51.100.7", 8443, "https://relay", relay = true)
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, relay),
            probe(Triple(localHttps, 3_000, true), Triple(relay, 100, true)),
        )
        assertEquals(localHttps, picked)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun aBetterAddressAnsweringAsTheGraceEndsStillWins() = runTest {
        val picked = PlexConnections.pickReachable(
            listOf(localHttps, remote),
            probe(Triple(localHttps, 1_000 + PlexConnections.GRACE_MS, true), Triple(remote, 1_000, true)),
        )
        assertEquals(localHttps, picked)
    }

    @Test
    fun whenNothingAnswersNothingIsPicked() = runTest {
        assertNull(PlexConnections.pickReachable(listOf(localHttps, remote), probe(Triple(localHttps, 4_000, false), Triple(remote, 300, false))))
        assertTrue(currentTime <= 4_000)
    }
}
