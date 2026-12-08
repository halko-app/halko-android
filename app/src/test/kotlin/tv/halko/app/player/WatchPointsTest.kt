// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPointsTest {
    private val minute = 60_000L
    private val film = 120 * minute
    private val episode = 45 * minute

    @Test
    fun `without a credits marker a title is finished at 90 percent`() {
        val points = WatchPoints(film, creditsStartMs = null)
        assertEquals(108 * minute, points.finishedAtMs)
        assertFalse(points.finished(108 * minute - 1))
        assertTrue(points.finished(108 * minute))
    }

    @Test
    fun `a credits marker after 70 percent finishes it there, before or after 90 percent`() {
        assertEquals(39 * minute, WatchPoints(episode, creditsStartMs = 39 * minute).finishedAtMs)
        assertEquals(44 * minute, WatchPoints(episode, creditsStartMs = 44 * minute).finishedAtMs)
    }

    @Test
    fun `a credits marker too early or past the end is not used`() {
        assertEquals(episode * 9 / 10, WatchPoints(episode, creditsStartMs = 30 * minute).finishedAtMs)
        assertEquals(episode * 9 / 10, WatchPoints(episode, creditsStartMs = episode + 1).finishedAtMs)
    }

    @Test
    fun `in progress from two minutes or five percent, whichever is later`() {
        assertEquals(6 * minute, WatchPoints(film, null).startedAtMs)
        assertEquals(2 * minute, WatchPoints(22 * minute, null).startedAtMs)
        assertFalse(WatchPoints(film, null).started(5 * minute))
        assertTrue(WatchPoints(film, null).started(6 * minute))
    }

    @Test
    fun `a very short title is in progress no later than its finished point`() {
        val points = WatchPoints(2 * minute, null)
        assertEquals(points.finishedAtMs, points.startedAtMs)
    }

    @Test
    fun `a finished stop is sent as the full runtime`() {
        val points = WatchPoints(episode, creditsStartMs = 39 * minute)
        assertEquals(episode, points.stopPosition(39 * minute + 10_000, startedFromMs = 20 * minute))
    }

    @Test
    fun `a stop part-way is sent as it is`() {
        val points = WatchPoints(film, null)
        assertEquals(50 * minute, points.stopPosition(50 * minute, startedFromMs = 30 * minute))
        assertEquals(50 * minute, points.reportPosition(50 * minute, startedFromMs = 30 * minute))
    }

    @Test
    fun `a stop before the in-progress point leaves things where the play started`() {
        val points = WatchPoints(film, null)
        // Resumed at 30 minutes, went back to the start to look at something, left.
        assertEquals(30 * minute, points.stopPosition(1 * minute, startedFromMs = 30 * minute))
        assertEquals(30 * minute, points.reportPosition(1 * minute, startedFromMs = 30 * minute))
        // Started from the beginning and left after a look.
        assertEquals(0L, points.stopPosition(3 * minute, startedFromMs = 0))
        assertEquals(0L, points.stopPosition(3 * minute, startedFromMs = null))
    }

    @Test
    fun `a heartbeat in the credits keeps the real position`() {
        val points = WatchPoints(episode, creditsStartMs = 39 * minute)
        assertEquals(40 * minute, points.reportPosition(40 * minute, startedFromMs = 0))
    }

    @Test
    fun `scrobbles stay under the services' watched mark until finished`() {
        val points = WatchPoints(film, null)
        assertEquals(50f, points.scrobblePercent(60 * minute), 0.001f)
        assertEquals(79.9f, points.scrobblePercent(100 * minute), 0.001f)
        assertEquals(100f, points.scrobblePercent(108 * minute), 0.001f)
    }

    @Test
    fun `an unknown runtime changes nothing`() {
        for (duration in listOf(null, 0L, -1L)) {
            val points = WatchPoints(duration, creditsStartMs = 10 * minute)
            assertNull(points.finishedAtMs)
            assertFalse(points.finished(500 * minute))
            assertEquals(30_000L, points.stopPosition(30_000, startedFromMs = 0))
            assertEquals(30_000L, points.reportPosition(30_000, startedFromMs = 0))
            assertEquals(0f, points.scrobblePercent(30_000), 0.001f)
        }
    }

    @Test
    fun `the services hear of a play once two minutes have really played`() {
        assertFalse(WatchPoints.announce(playedMs = 119_999))
        assertTrue(WatchPoints.announce(playedMs = 120_000))
    }
}
