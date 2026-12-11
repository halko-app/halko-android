// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.ProviderException

class ServerReachTest {
    private val den = SourceId("den")
    private val box = SourceId("box")

    @Test
    fun `a refused or never-made connection is offline`() {
        assertEquals(ServerReach.Why.OFFLINE, ServerReach.why(java.net.ConnectException("Connection refused")))
        assertEquals(ServerReach.Why.OFFLINE, ServerReach.why(java.net.NoRouteToHostException("Host unreachable")))
        assertEquals(ServerReach.Why.OFFLINE, ServerReach.why(java.net.UnknownHostException("media.example")))
        assertEquals(ServerReach.Why.OFFLINE, ServerReach.why(tv.halko.app.provider.plex.PlexUnreachableException("Den")))
        assertEquals(
            ServerReach.Why.OFFLINE,
            ServerReach.why(java.net.SocketTimeoutException("failed to connect to /192.168.1.20 (port 8096) after 5000ms")),
        )
    }

    @Test
    fun `a read that runs out of time is not answering`() {
        assertEquals(ServerReach.Why.NOT_ANSWERING, ServerReach.why(java.net.SocketTimeoutException("timeout")))
        assertEquals(ServerReach.Why.NOT_ANSWERING, ServerReach.why(java.io.InterruptedIOException("timeout")))
    }

    @Test
    fun `the reason is found inside a wrapped error`() {
        val wrapped = ProviderException("Couldn't reach the server", java.net.ConnectException("Connection refused"))
        assertEquals(ServerReach.Why.OFFLINE, ServerReach.why(RuntimeException(wrapped)))
    }

    @Test
    fun `an answer with an error means the server is there`() {
        assertNull(ServerReach.why(ProviderException("Sign in again")))
        assertNull(ServerReach.why(java.io.IOException("HTTP 500")))
        assertNull(ServerReach.why(java.io.InterruptedIOException("interrupted")))
    }

    @Test
    fun `the side menu names one or two servers and counts more`() {
        assertNull(ServerReach.statusLine(emptyList()))
        assertEquals("Den is offline", ServerReach.statusLine(listOf("Den")))
        assertEquals("Den and Media box are offline", ServerReach.statusLine(listOf("Den", "Media box")))
        assertEquals("3 servers are offline", ServerReach.statusLine(listOf("Den", "Media box", "Loft")))
    }

    @Test
    fun `a server is offline until it next answers`() {
        val reach = ServerReach()
        reach.failed(den, java.net.ConnectException())
        reach.failed(box, java.net.SocketTimeoutException("timeout"))
        assertEquals(setOf(den), reach.offline.value)
        reach.answered(den)
        assertEquals(emptySet<SourceId>(), reach.offline.value)
    }
}
