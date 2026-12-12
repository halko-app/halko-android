// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionArtworkTest {
    private val opaque: (String) -> String = { "content://artwork/${it.hashCode()}" }

    @Test
    fun `the server's own address never reaches the media session`() {
        val plex = "http://192.168.1.20:32400/photo/:/transcode?url=%2Fart&X-Plex-Token=abc123"
        assertEquals(opaque(plex), sessionArtwork(plex, null, opaque))
    }

    @Test
    fun `the backdrop comes first, then the poster`() {
        assertEquals(opaque("http://192.168.1.20/backdrop.jpg"), sessionArtwork("http://192.168.1.20/backdrop.jpg", "http://192.168.1.20/poster.jpg", opaque))
        assertEquals(opaque("http://192.168.1.20/poster.jpg"), sessionArtwork(null, "http://192.168.1.20/poster.jpg", opaque))
    }

    @Test
    fun `an empty address gives way to the next`() {
        assertEquals(opaque("http://192.168.1.20/poster.jpg"), sessionArtwork("", "http://192.168.1.20/poster.jpg", opaque))
    }

    @Test
    fun `no artwork gives none`() {
        assertNull(sessionArtwork(null, " ", opaque))
    }
}
