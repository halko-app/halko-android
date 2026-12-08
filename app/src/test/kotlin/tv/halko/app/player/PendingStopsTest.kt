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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId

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
    fun `a title reopened soon after its stop starts where the stop said`() {
        var now = 0L
        val stops = PendingStops(now = { now })
        val film = MediaRef(SourceId("plex:a"), "42")
        stops.stopped("me", film, 1_446_402)
        now += 9_000
        assertEquals(1_446_402L, stops.resumeAt("me", film))
        assertNull(stops.resumeAt("me", MediaRef(SourceId("plex:a"), "43")))
    }

    @Test
    fun `a stop's position is trusted only for a short while`() {
        var now = 0L
        val stops = PendingStops(now = { now })
        val film = MediaRef(SourceId("plex:a"), "42")
        stops.stopped("me", film, 1_446_402)
        now += PendingStops.TRUST_STOP_MS + 1
        assertNull(stops.resumeAt("me", film))
    }

    @Test
    fun `a finished play leaves no position behind`() {
        val stops = PendingStops(now = { 0L })
        val film = MediaRef(SourceId("plex:a"), "42")
        stops.stopped("me", film, 1_446_402)
        stops.stopped("me", film, null)
        assertNull(stops.resumeAt("me", film))
    }

    @Test
    fun `finished stops are forgotten`() = runTest {
        val stops = PendingStops()
        stops.track("plex:a", launch { delay(100) })
        advanceTimeBy(200)
        runCurrent()
        assertTrue(stops.isEmpty())
    }

    @Test
    fun `another profile's stop is not where this profile resumes`() {
        val stops = PendingStops(now = { 0L })
        val film = MediaRef(SourceId("plex:a"), "42")
        stops.stopped("parent", film, 1_446_402)
        assertNull(stops.resumeAt("child", film))
        assertEquals(1_446_402L, stops.resumeAt("parent", film))
    }
}
