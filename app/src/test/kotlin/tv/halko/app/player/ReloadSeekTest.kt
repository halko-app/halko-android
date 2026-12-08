// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReloadSeekTest {
    @Test
    fun `a seek while no new stream is loading is not kept`() {
        val r = ReloadSeek()
        r.seeked(60_000)
        assertNull(r.take())
    }

    @Test
    fun `the latest seek made while the new stream loads is applied once`() {
        val r = ReloadSeek()
        r.begin()
        r.seeked(60_000)
        r.seeked(90_000)
        assertEquals(90_000L, r.take())
        // Taken: the new stream is in, so later seeks go to it directly.
        r.seeked(120_000)
        assertNull(r.take())
    }

    @Test
    fun `a reload with no seek leaves the start point alone`() {
        val r = ReloadSeek()
        r.begin()
        assertNull(r.take())
    }

    @Test
    fun `a new reload forgets a seek from one that never finished`() {
        val r = ReloadSeek()
        r.begin()
        r.seeked(60_000)
        r.begin()
        assertNull(r.take())
    }

    @Test
    fun `a cancelled reload keeps nothing`() {
        val r = ReloadSeek()
        r.begin()
        r.seeked(60_000)
        r.cancel()
        r.seeked(70_000)
        assertNull(r.take())
    }
}
