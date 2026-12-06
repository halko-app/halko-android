// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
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
    fun `an unreachable host is told apart from a wrong path`() {
        assertTrue(ServerAddress.isUnreachable(ConnectException()))
        assertTrue(ServerAddress.isUnreachable(UnknownHostException("nas")))
        assertFalse(ServerAddress.isUnreachable(java.io.IOException("HTTP 404")))
    }
}
