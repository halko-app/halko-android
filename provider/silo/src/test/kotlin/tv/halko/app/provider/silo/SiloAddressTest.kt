// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiloAddressTest {
    @Test
    fun `a bare host gets a scheme and the default port`() {
        assertEquals("http://nas:8090/", SiloAuth.parseServerUrl("nas")?.toString())
    }

    @Test
    fun `a pasted browser address loses its query and fragment but keeps its path for trying`() {
        assertEquals(
            "http://192.168.1.20:8090/activate",
            SiloAuth.parseServerUrl("http://192.168.1.20:8090/activate?code=1234#top")?.toString(),
        )
    }

    @Test
    fun `an IPv6 address without a port gets the default port, and keeps one it has`() {
        assertEquals("http://[::1]:8090/", SiloAuth.parseServerUrl("[::1]")?.toString())
        assertEquals("http://[2001:db8::1]:8090/", SiloAuth.parseServerUrl("http://[2001:db8::1]")?.toString())
        assertEquals("http://[::1]:9000/", SiloAuth.parseServerUrl("[::1]:9000")?.toString())
        assertEquals("http://nas:9000/", SiloAuth.parseServerUrl("nas:9000")?.toString())
        assertEquals("http://nas:8090/", SiloAuth.parseServerUrl("http://nas?time=12:34")?.toString())
        // A number after a colon in the sign-in part isn't a port.
        assertEquals(8090, SiloAuth.parseServerUrl("http://user:1234@nas")?.port)
    }

    @Test
    fun `nothing gives no address`() {
        assertNull(SiloAuth.parseServerUrl("  "))
    }
}
