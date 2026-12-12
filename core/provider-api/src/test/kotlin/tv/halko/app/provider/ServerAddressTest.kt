// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ServerAddressTest {
    @Test
    fun `paths are tried longest first and end at the root`() {
        assertEquals(listOf("/web/index.html", "/web", "/"), ServerAddress.pathsToTry("/web/index.html"))
        assertEquals(listOf("/jellyfin", "/"), ServerAddress.pathsToTry("/jellyfin/"))
        assertEquals(listOf("/"), ServerAddress.pathsToTry("/"))
        assertEquals(listOf("/"), ServerAddress.pathsToTry(""))
    }

    @Test
    fun `the person is told when their address was shortened and not otherwise`() {
        assertEquals(
            "The address you entered didn't answer, so Halko saved http://192.168.1.20:8096 instead.",
            ServerAddress.shortenedNote("http://192.168.1.20:8096/web/index.html#/home", "http://192.168.1.20:8096/"),
        )
        assertEquals(
            "The address you entered didn't answer, so Halko saved https://media.example.com/jellyfin instead.",
            ServerAddress.shortenedNote("https://media.example.com/jellyfin/web/", "https://media.example.com/jellyfin"),
        )
        // Only the scheme, the port, a trailing slash, a query or Emby's own folder differ: nothing to say.
        assertNull(ServerAddress.shortenedNote("192.168.1.20", "http://192.168.1.20:8096/"))
        assertNull(ServerAddress.shortenedNote("https://h.example/jellyfin/", "https://h.example/jellyfin"))
        assertNull(ServerAddress.shortenedNote("nas:8096", "http://nas:8096/emby"))
        assertNull(ServerAddress.shortenedNote("http://h:8096/?x=1", "http://h:8096/"))
    }

    @Test
    fun `an unreachable host is told apart from a wrong path`() {
        assertTrue(ServerAddress.isUnreachable(ConnectException()))
        assertTrue(ServerAddress.isUnreachable(NoRouteToHostException()))
        assertTrue(ServerAddress.isUnreachable(SocketTimeoutException("Connect timed out")))
        assertFalse(ServerAddress.isUnreachable(SocketTimeoutException("Read timed out")))
        assertFalse(ServerAddress.isUnreachable(SocketTimeoutException()))
        assertTrue(ServerAddress.isUnreachable(UnknownHostException("nas")))
        assertFalse(ServerAddress.isUnreachable(java.io.IOException("HTTP 404")))
    }

    @Test
    fun `the same server is recognised however its address is typed`() {
        val saved = "http://192.168.1.20:8096"
        assertTrue(ServerAddress.same("http://192.168.1.20:8096/", saved))
        assertTrue(ServerAddress.same("HTTP://192.168.1.20:8096/web/index.html#/home", saved))
        assertTrue(ServerAddress.same("192.168.1.20:8096", saved))
        assertTrue(ServerAddress.same("https://media.example.com", "https://media.example.com:443/"))
    }

    @Test
    fun `a different host, port or folder is a different server`() {
        assertFalse(ServerAddress.same("http://den.example.com:8096", "http://media.example.com:8096"))
        assertFalse(ServerAddress.same("http://192.168.1.20:8920", "http://192.168.1.20:8096"))
        assertFalse(ServerAddress.same("http://media.example.com/emby", "http://media.example.com/jellyfin"))
        assertFalse(ServerAddress.same("http://media.example.com/jellyfinx", "http://media.example.com/jellyfin"))
        assertFalse(ServerAddress.same("", "http://media.example.com"))
    }
}
