// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvUserAgentsTest {

    private fun sent(playlist: String?): String? {
        var seen: String? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            seen = chain.request().header("User-Agent")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("".toResponseBody()).build()
        }.build()
        runBlocking { IptvHttp(client, playlist).text("http://192.168.1.20/list.m3u") }
        return seen
    }

    @Test
    fun `VLC's identity is sent unless told otherwise`() {
        assertEquals("VLC/3.0.21 LibVLC/3.0.21", sent(playlist = null))
        assertEquals("MyBox/1.0", sent(playlist = "MyBox/1.0"))
        assertEquals("VLC/3.0.21 LibVLC/3.0.21", IptvUserAgents.DEFAULT)
        assertEquals("VLC", IptvUserAgents.labelFor(IptvUserAgents.DEFAULT))
        assertEquals(listOf("VLC", "Halko"), IptvUserAgents.PRESETS.map { it.label })
    }

    @Test
    fun `the old default, stored without being chosen, moves to the new one`() {
        assertEquals(IptvUserAgents.DEFAULT, IptvUserAgents.fromSettings(saved = null, older = null))
        assertEquals(IptvUserAgents.DEFAULT, IptvUserAgents.fromSettings(saved = null, older = "Halko/1.0"))
        assertEquals("MyBox/1.0", IptvUserAgents.fromSettings(saved = null, older = "MyBox/1.0"))
        // Chosen since: kept, Halko's own included.
        assertEquals("Halko/1.0", IptvUserAgents.fromSettings(saved = "Halko/1.0", older = "MyBox/1.0"))
        assertEquals(IptvUserAgents.DEFAULT, IptvUserAgents.fromSettings(saved = " ", older = " "))
    }

    @Test
    fun playlistOverrideWinsOverSettings() {
        assertEquals("MyBox/1.0", IptvUserAgents.resolve("  MyBox/1.0 ", "Example/3.0 (Android)"))
    }

    @Test
    fun blankValuesFallBack() {
        assertEquals("Example/3.0 (Android)", IptvUserAgents.resolve("  ", "Example/3.0 (Android)"))
        assertEquals(IptvUserAgents.DEFAULT, IptvUserAgents.resolve(null, " "))
    }

    @Test
    fun customStringsHaveNoPresetLabel() {
        assertNull(IptvUserAgents.labelFor("Something/2.0"))
    }

    @Test
    fun `sanitize keeps printable ascii and rejects header injection`() {
        assertEquals("Example/3.0 (Android)", IptvUserAgents.sanitize("  Example/3.0 (Android) "))
        assertNull(IptvUserAgents.sanitize("Agent\r\nX-Evil: 1"))
        assertNull(IptvUserAgents.sanitize("Agent\u00e9"))
        assertNull(IptvUserAgents.sanitize("   "))
        assertNull(IptvUserAgents.sanitize("a".repeat(IptvUserAgents.MAX_LENGTH + 1)))
    }
}
