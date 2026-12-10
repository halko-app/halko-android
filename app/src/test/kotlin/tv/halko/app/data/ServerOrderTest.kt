// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

class ServerOrderTest {
    private fun cfg(id: String, v: String = "1") = SourceConfig(SourceId(id), "plex", id, mapOf("v" to v))
    private fun ids(list: List<SourceConfig>) = list.map { it.id.value }

    @Test
    fun `re-adding a server keeps its place`() {
        val merged = ServerOrder.merged(listOf(cfg("a"), cfg("b"), cfg("c")), listOf(cfg("b", "2")))
        assertEquals(listOf("a", "b", "c"), ids(merged))
        assertEquals("2", merged[1].values["v"])
    }

    @Test
    fun `new servers join at the end`() {
        assertEquals(listOf("a", "b", "c"), ids(ServerOrder.merged(listOf(cfg("a"), cfg("b")), listOf(cfg("c")))))
    }

    @Test
    fun `reordering by ids puts them in that order and keeps the rest after`() {
        val saved = listOf(cfg("a"), cfg("b"), cfg("c"))
        assertEquals(listOf("c", "a", "b"), ids(ServerOrder.reordered(saved, listOf(SourceId("c"), SourceId("zz"), SourceId("a")))))
    }

    @Test
    fun `switching a server's user keeps its place, even under a new id`() {
        val saved = listOf(cfg("a"), cfg("b"), cfg("c"))
        val result = ServerOrder.replaced(saved, SourceId("b"), listOf(cfg("b2")))
        assertEquals(listOf("a", "b2", "c"), result.map { it.id.value })
    }

    @Test
    fun `moving a server applies to the order it is given, so two quick moves add up`() {
        val saved = listOf(cfg("a"), cfg("b"), cfg("c"))
        val once = ServerOrder.moved(saved, SourceId("a"), 1)
        assertEquals(listOf("b", "a", "c"), ids(once))
        assertEquals(listOf("b", "c", "a"), ids(ServerOrder.moved(once, SourceId("a"), 1)))
    }

    @Test
    fun `a move past either end or of an unknown server changes nothing`() {
        val saved = listOf(cfg("a"), cfg("b"))
        assertEquals(listOf("a", "b"), ids(ServerOrder.moved(saved, SourceId("a"), -1)))
        assertEquals(listOf("a", "b"), ids(ServerOrder.moved(saved, SourceId("b"), 3)))
        assertEquals(listOf("a", "b"), ids(ServerOrder.moved(saved, SourceId("x"), 1)))
    }

    @Test
    fun `signing in again keeps the second address, unless it is the one signed in at`() {
        fun at(url: String, second: String? = null) =
            SourceConfig(SourceId("a"), "jellyfin", "a", mapOf("url" to url) + (second?.let { mapOf("secondUrl" to it) } ?: emptyMap()))
        val saved = listOf(at("http://192.168.1.20:8096/", "https://den.example.com/"))
        assertEquals("https://den.example.com/", ServerOrder.merged(saved, listOf(at("http://192.168.1.20:8096/"))).single().values["secondUrl"])
        assertEquals(null, ServerOrder.merged(saved, listOf(at("https://den.example.com/"))).single().values["secondUrl"])
    }

    @Test
    fun `a second address is edited in full, so saving it unchanged keeps its port`() {
        fun edited(second: String) =
            tv.halko.app.ui.sources.savedSecondAddress(SourceConfig(SourceId("a"), "silo", "a", mapOf("secondUrl" to second)))
        assertEquals("http://den.example.com:80", edited("http://den.example.com/"))
        assertEquals("http://den.example.com:80/media", edited("http://den.example.com/media"))
        assertEquals("http://192.168.1.20:8090", edited("http://192.168.1.20:8090/"))
        assertEquals("https://den.example.com", edited("https://den.example.com/emby"))
    }
}
