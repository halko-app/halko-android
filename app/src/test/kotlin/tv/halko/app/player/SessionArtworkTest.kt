// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionArtworkTest {
    @Test
    fun `an address with a server token is never shared`() {
        assertNull(sessionArtwork("http://192.168.1.20:32400/photo/:/transcode?width=960&url=%2Fart&X-Plex-Token=abc123"))
    }

    @Test
    fun `an api key, password or signature in the query keeps it private`() {
        assertNull(sessionArtwork("http://192.168.1.20:8096/Items/1/Images/Primary?api_key=abc"))
        assertNull(sessionArtwork("http://example.test/logo.png?username=den&password=secret"))
        assertNull(sessionArtwork("http://example.test/art.jpg?access_token=abc"))
        assertNull(sessionArtwork("http://example.test/art.jpg?sig=abc"))
    }

    @Test
    fun `the first address without credentials is used`() {
        assertEquals(
            "https://image.example.test/poster.jpg",
            sessionArtwork("http://192.168.1.20:32400/art?X-Plex-Token=abc", "https://image.example.test/poster.jpg"),
        )
    }

    @Test
    fun `an ordinary image address is shared`() {
        assertEquals(
            "http://192.168.1.20:8096/Items/1/Images/Backdrop?maxWidth=1280",
            sessionArtwork("http://192.168.1.20:8096/Items/1/Images/Backdrop?maxWidth=1280"),
        )
    }

    @Test
    fun `no artwork gives none`() {
        assertNull(sessionArtwork(null, null))
    }
}
