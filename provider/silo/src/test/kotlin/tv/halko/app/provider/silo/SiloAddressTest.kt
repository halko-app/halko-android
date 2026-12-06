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
    fun `nothing gives no address`() {
        assertNull(SiloAuth.parseServerUrl("  "))
    }
}
