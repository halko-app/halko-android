// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingStopsTest {

    @Test
    fun `a new session waits for the same server's stop to finish`() = runTest {
        val stops = PendingStops()
        val sent = CompletableDeferred<Unit>()
        stops.track("plex:a", launch { sent.await() })
        val waiting = async { stops.await("plex:a"); currentTime }
        advanceTimeBy(1_500)
        runCurrent()
        assertFalse(waiting.isCompleted)
        sent.complete(Unit)
        assertEquals(1_500L, waiting.await())
    }

    @Test
    fun `another server's stop is not waited for`() = runTest {
        val stops = PendingStops()
        stops.track("plex:a", launch { delay(10_000) })
        val waited = async { stops.await("silo:b"); currentTime }
        assertEquals(0L, waited.await())
    }

    @Test
    fun `a stop that never answers holds a start only up to the limit`() = runTest {
        val stops = PendingStops(limitMs = 5_000)
        stops.track("plex:a", launch { delay(60_000) })
        val waited = async { stops.await("plex:a"); currentTime }
        assertEquals(5_000L, waited.await())
    }

    @Test
    fun `finished stops are forgotten`() = runTest {
        val stops = PendingStops()
        stops.track("plex:a", launch { delay(100) })
        advanceTimeBy(200)
        runCurrent()
        assertTrue(stops.isEmpty())
    }
}
