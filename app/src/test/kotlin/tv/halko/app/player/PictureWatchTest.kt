// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.player.PictureWatch.Video

class PictureWatchTest {

    @Test
    fun `a dropped picture is given up on at once`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(PictureWatch.video(hasPicture = true, chosen = false))
        assertTrue(watch.missing(0))
        assertFalse("only once", watch.missing(1))
    }

    @Test
    fun `sound only streams are left alone`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(PictureWatch.video(hasPicture = false, chosen = false))
        watch.playing(true, 0)
        assertFalse(watch.missing(60_000))
    }

    @Test
    fun `no first frame after the limit of playing time`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(Video.CHOSEN)
        watch.playing(true, 1_000)
        assertEquals(6_000L, watch.dueInMs(1_000))
        assertFalse(watch.missing(6_999))
        assertTrue(watch.missing(7_000))
    }

    @Test
    fun `buffering and pauses don't count`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(Video.CHOSEN)
        watch.playing(true, 0)
        watch.playing(false, 4_000)
        assertFalse(watch.missing(30_000))
        assertNull(watch.dueInMs(30_000))
        watch.playing(true, 30_000)
        assertEquals(2_000L, watch.dueInMs(30_000))
        assertFalse(watch.missing(31_999))
        assertTrue(watch.missing(32_000))
    }

    @Test
    fun `a shown frame ends the watch`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(Video.CHOSEN)
        watch.playing(true, 0)
        watch.shown()
        assertFalse(watch.missing(60_000))
        assertNull(watch.dueInMs(60_000))
    }

    @Test
    fun `a new stream starts the clock again`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.tracks(Video.CHOSEN)
        watch.playing(true, 0)
        assertTrue(watch.missing(6_000))
        watch.restart()
        watch.tracks(Video.CHOSEN)
        watch.playing(true, 10_000)
        assertFalse(watch.missing(15_000))
        assertTrue(watch.missing(16_000))
    }

    @Test
    fun `nothing before the tracks are known`() {
        val watch = PictureWatch(limitMs = 6_000)
        watch.playing(true, 0)
        assertFalse(watch.missing(60_000))
    }
}
