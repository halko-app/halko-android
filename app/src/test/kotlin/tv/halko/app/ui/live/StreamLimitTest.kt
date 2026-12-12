// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.provider.StreamAllowance

class StreamLimitTest {

    @Test
    fun `nothing open, no wait`() = runTest {
        OpenStreams().awaitClosed()
        assertEquals(0L, currentTime)
    }

    @Test
    fun `the next channel waits for the old connection to close`() = runTest {
        val streams = OpenStreams().apply { opened() }
        val waited = async { streams.awaitClosed(); currentTime }
        advanceTimeBy(120)
        runCurrent()
        assertFalse(waited.isCompleted)
        streams.closed()
        assertEquals(120L, waited.await())
    }

    @Test
    fun `a connection that won't close holds the change up for 300 ms at most`() = runTest {
        val streams = OpenStreams().apply { opened(); opened(); closed() }
        streams.awaitClosed()
        assertEquals(300L, currentTime)
        assertEquals(1, streams.count)
    }

    @Test
    fun `an extra close never counts below zero`() {
        val streams = OpenStreams().apply { closed(); opened() }
        assertEquals(1, streams.count)
    }

    @Test
    fun `only refusals may mean the streams are all in use`() {
        listOf(401, 403, 456, 458, 509).forEach { assertTrue("$it", StreamLimit.mayBeFull(it)) }
        // Too busy is brief: it keeps the usual three retries.
        listOf(null, 404, 429, 500, 502).forEach { assertFalse("$it", StreamLimit.mayBeFull(it)) }
    }

    @Test
    fun `full only when the account says every stream is open`() {
        assertTrue(StreamLimit.full(StreamAllowance(1, 1)))
        assertTrue(StreamLimit.full(StreamAllowance(2, 3)))
        assertFalse(StreamLimit.full(StreamAllowance(2, 1)))
        assertFalse(StreamLimit.full(StreamAllowance(1, null)))
        assertFalse(StreamLimit.full(null))
    }

    @Test
    fun `the words name the playlist and its limit`() {
        assertEquals(
            "Den allows one stream at a time, and it's in use. Stop it on any other device, or wait a minute, then try again.",
            StreamLimit.message("Den", 1),
        )
        assertEquals(
            "Den allows 2 streams at a time, and all of them are in use. Stop one on another device, or wait a minute, then try again.",
            StreamLimit.message("Den", 2),
        )
    }

    @Test
    fun `the playlist summary shows the limit`() {
        val status = PlaylistStatus(channelCount = 20, streamLimit = 1)
        assertEquals("20 channels · 1 stream at a time", status.summary())
        assertEquals("20 channels · 3 streams at a time", status.copy(streamLimit = 3).summary())
        assertEquals("20 channels", status.copy(streamLimit = null).summary())
    }
}
