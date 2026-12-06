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
}
