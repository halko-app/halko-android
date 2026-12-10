// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class ContinueAgeTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day

    private fun copy(source: String, watchedDaysAgo: Long?) = MediaItem(
        MediaRef(SourceId(source), "1"), MediaType.MOVIE, "Film",
        watchState = WatchState(positionMs = 60_000, lastWatchedAtEpochMs = watchedDaysAgo?.let { now - it * day }),
    )

    @Test
    fun `off keeps everything`() {
        assertTrue(ContinueAge.keeps(listOf(copy("den", 900)), days = 0, nowMs = now))
    }

    @Test
    fun `a title watched within the limit stays, one past it goes`() {
        assertTrue(ContinueAge.keeps(listOf(copy("den", 29)), days = 30, nowMs = now))
        assertTrue(ContinueAge.keeps(listOf(copy("den", 30)), days = 30, nowMs = now))
        assertFalse(ContinueAge.keeps(listOf(copy("den", 31)), days = 30, nowMs = now))
    }

    @Test
    fun `the newest copy across servers counts`() {
        assertTrue(ContinueAge.keeps(listOf(copy("den", 200), copy("media-box", 3)), days = 30, nowMs = now))
    }

    @Test
    fun `a title with no date stays, so nothing goes by mistake`() {
        assertTrue(ContinueAge.keeps(listOf(copy("den", null)), days = 30, nowMs = now))
    }

    @Test
    fun `an old copy doesn't push out one with no date from another server`() {
        // The undated copy may be a next episode a server already kept for being recent; the old one can't outvote it.
        assertTrue(ContinueAge.keeps(listOf(copy("den", 200), copy("media-box", null)), days = 30, nowMs = now))
    }

    @Test
    fun `the choices start with off and each has a label`() {
        assertEquals(0, ContinueAge.CHOICES.first())
        assertEquals("Never", ContinueAge.label(0))
        assertEquals("After 30 days", ContinueAge.label(30))
        assertEquals("After a year", ContinueAge.label(365))
    }

    @Test
    fun `stepping through the choices comes round to off`() {
        var days = 0
        repeat(ContinueAge.CHOICES.size) { days = ContinueAge.next(days) }
        assertEquals(0, days)
        assertEquals(ContinueAge.CHOICES[1], ContinueAge.next(0))
        assertEquals(ContinueAge.CHOICES[1], ContinueAge.next(12345))
    }
}
