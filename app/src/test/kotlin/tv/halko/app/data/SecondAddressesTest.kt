// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SourceKeys

class SecondAddressesTest {
    private val asked = mutableListOf<String>()
    private val down = mutableSetOf<String>()
    private var same = true
    private var firstBack = false
    private var time = 0L
    private var configs = emptyList<SourceConfig>()

    private val addresses = SecondAddresses(
        configs = { configs },
        isAt = { _, url -> if (url.host == "192.168.1.20") firstBack else same },
        background = { it() },
        now = { time },
    )

    private val client = OkHttpClient.Builder().addInterceptor(addresses).addInterceptor { chain ->
        val url = chain.request().url
        asked += url.toString()
        if (url.host in down) throw ConnectException("Failed to connect")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (url.encodedPath == "/broken") 500 else 200)
            .message("").body("".toResponseBody()).build()
    }.build()

    private fun server(first: String, second: String?, id: String = "jellyfin:1") = SourceConfig(
        id = SourceId(id),
        factoryKind = "jellyfin",
        displayName = "Den",
        values = mapOf("url" to first) + (second?.let { mapOf(SourceKeys.SECOND_URL to it) } ?: emptyMap()),
    )

    private fun get(url: String): Int = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    private fun home() = run { configs = listOf(server("http://192.168.1.20:8096/", "https://den.example.com/media")) }

    @Test
    fun `the first address is used while it answers`() {
        home()
        get("http://192.168.1.20:8096/Items?a=1")
        assertEquals(listOf("http://192.168.1.20:8096/Items?a=1"), asked)
    }

    @Test
    fun `a first address that can't be reached sends the request to the second, and the next ones straight there`() {
        home()
        down += "192.168.1.20"
        assertEquals(200, get("http://192.168.1.20:8096/Items?a=1"))
        asked.clear()
        get("http://192.168.1.20:8096/Items/2")
        assertEquals(listOf("https://den.example.com/media/Items/2"), asked)
        assertEquals(
            "https://den.example.com/media/Videos/1/stream?x=2".toHttpUrl(),
            addresses.inUse("http://192.168.1.20:8096/Videos/1/stream?x=2".toHttpUrl()),
        )
    }

    @Test
    fun `a server that answers with an error stays on its first address`() {
        home()
        assertEquals(500, get("http://192.168.1.20:8096/broken"))
        assertEquals(1, asked.size)
    }

    @Test
    fun `nothing goes to a second address that is another server`() {
        home()
        same = false
        down += "192.168.1.20"
        assertThrows(IOException::class.java) { get("http://192.168.1.20:8096/Items") }
        assertEquals(1, asked.size)
    }

    @Test
    fun `with both down the first address's failure is told`() {
        home()
        down += listOf("192.168.1.20", "den.example.com")
        assertThrows(ConnectException::class.java) { get("http://192.168.1.20:8096/Items") }
        assertEquals("http://192.168.1.20:8096/x".toHttpUrl(), addresses.inUse("http://192.168.1.20:8096/x".toHttpUrl()))
    }

    @Test
    fun `the first address is used again once it answers`() {
        home()
        down += "192.168.1.20"
        get("http://192.168.1.20:8096/Items")
        down.clear()
        firstBack = true
        time += TimeUnit.SECONDS.toNanos(30)
        get("http://192.168.1.20:8096/Items") // too soon to ask
        time += TimeUnit.SECONDS.toNanos(31)
        get("http://192.168.1.20:8096/Items")
        asked.clear()
        get("http://192.168.1.20:8096/Items")
        assertEquals(listOf("http://192.168.1.20:8096/Items"), asked)
    }

    @Test
    fun `a second address that goes away falls back to the first, if the server is there`() {
        home()
        down += "192.168.1.20"
        get("http://192.168.1.20:8096/Items")
        down.clear()
        down += "den.example.com"
        // Something else is at the home address on this network: nothing is sent to it.
        asked.clear()
        assertThrows(IOException::class.java) { get("http://192.168.1.20:8096/Items") }
        assertTrue(asked.none { "192.168" in it })
        firstBack = true
        time += TimeUnit.SECONDS.toNanos(11)
        assertEquals(200, get("http://192.168.1.20:8096/Items"))
        asked.clear()
        get("http://192.168.1.20:8096/Items")
        assertEquals(listOf("http://192.168.1.20:8096/Items"), asked)
    }

    @Test
    fun `other servers and other ports are left alone`() {
        home()
        down += "192.168.1.20"
        assertThrows(IOException::class.java) { get("http://192.168.1.20:9000/Items") }
        assertEquals(listOf("http://192.168.1.20:9000/Items"), asked)
    }

    @Test
    fun `a server in a folder only takes what is in it, and Emby's streams leave its emby folder out`() {
        configs = listOf(server("http://192.168.1.20:8096/tv/emby", "https://den.example.com/emby"))
        down += "192.168.1.20"
        get("http://192.168.1.20:8096/tv/emby/Items")
        get("http://192.168.1.20:8096/tv/videos/1")
        assertEquals(listOf("https://den.example.com/emby/Items", "https://den.example.com/videos/1"), asked.filter { "example" in it })
        assertThrows(IOException::class.java) { get("http://192.168.1.20:8096/tvother") }
    }

    @Test
    fun `saving servers again keeps the address in use`() {
        home()
        down += "192.168.1.20"
        get("http://192.168.1.20:8096/Items")
        home()
        asked.clear()
        get("http://192.168.1.20:8096/Items")
        assertEquals(1, asked.size)
        configs = listOf(server("http://192.168.1.20:8096/", null))
        assertThrows(IOException::class.java) { get("http://192.168.1.20:8096/Items") }
    }
}
