// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLossTest {

    @Test
    fun `network errors mean the connection was lost, file and format errors don't`() {
        assertTrue(ConnectionLoss.lost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertTrue(ConnectionLoss.lost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null))
        assertTrue(ConnectionLoss.lost(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null))
        assertFalse(ConnectionLoss.lost(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, null))
        assertFalse(ConnectionLoss.lost(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null))
    }

    @Test
    fun `a bad answer counts only when the server is failing or busy`() {
        val bad = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        listOf(408, 429, 500, 503).forEach { assertTrue("$it", ConnectionLoss.lost(bad, it)) }
        listOf(401, 404, 410).forEach { assertFalse("$it", ConnectionLoss.lost(bad, it)) }
        assertFalse(ConnectionLoss.lost(bad, null))
    }

    @Test
    fun `retries double up to fifteen seconds and give up after about two minutes`() {
        val backoff = Backoff()
        val waits = generateSequence { backoff.next() }.toList()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L), waits.take(5))
        assertTrue(waits.drop(4).all { it == 15_000L })
        assertTrue(waits.sum() in 105_000L..135_000L)
        assertNull(backoff.next())
        backoff.reset()
        assertEquals(1_000L, backoff.next())
    }

    @Test
    fun `a server's own wait is capped to what is left of the two minutes`() {
        val backoff = Backoff()
        assertEquals(120_000L, backoff.serverAsked(3_600_000L))
        assertNull(backoff.serverAsked(1_000L))
        assertNull(backoff.next())
    }

    @Test
    fun `a server's wait stands in for the next step and is charged in full`() {
        val backoff = Backoff()
        assertEquals(20_000L, backoff.serverAsked(20_000L))
        val rest = generateSequence { backoff.next() }.toList()
        // The steps go on from where they were (two seconds), and the twenty seconds already waited count.
        assertEquals(2_000L, rest.first())
        assertEquals(104_000L, rest.sum())
    }

    @Test
    fun `a server's wait never runs past the two minutes, even by a step`() {
        val backoff = Backoff()
        assertEquals(119_000L, backoff.serverAsked(119_000L))
        assertEquals(1_000L, backoff.serverAsked(10_000L))
    }

    @Test
    fun `a server asking for no wait still waits the step`() {
        val backoff = Backoff()
        assertEquals(1_000L, backoff.serverAsked(0L))
    }
}
