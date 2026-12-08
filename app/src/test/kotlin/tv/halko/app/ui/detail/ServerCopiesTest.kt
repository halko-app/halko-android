// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class ServerCopiesTest {
    private fun copy(source: String, id: String) = MediaItem(MediaRef(SourceId(source), id), MediaType.MOVIE, "Heat")
    private val names = mapOf("plex1" to "Home Plex", "silo1" to "Silo", "plex2" to "Home Plex")

    @Test
    fun `single server gives no picker`() {
        val current = MediaRef(SourceId("plex1"), "1")
        assertTrue(serverCopies(current, listOf(copy("plex1", "1")), { names.getValue(it.value) }).isEmpty())
        assertTrue(serverCopies(current, emptyList(), { names.getValue(it.value) }).isEmpty())
    }

    @Test
    fun `current server first then one entry per other server`() {
        val current = MediaRef(SourceId("plex1"), "1")
        val result = serverCopies(
            current,
            listOf(copy("silo1", "a"), copy("plex1", "1"), copy("silo1", "b")),
            { names.getValue(it.value) },
        )
        assertEquals(listOf("Home Plex", "Silo"), result.map { it.serverName })
        assertEquals(listOf(true, false), result.map { it.current })
        assertEquals("a", result[1].ref.itemId)
    }

    @Test
    fun `duplicate display names are disambiguated`() {
        val current = MediaRef(SourceId("plex1"), "1")
        val result = serverCopies(current, listOf(copy("plex2", "9")), { names.getValue(it.value) })
        assertEquals(listOf("Home Plex (plex1)", "Home Plex (plex2)"), result.map { it.serverName })
    }

    @Test
    fun `servers with the same name but a different type are told apart by their logos`() {
        val current = MediaRef(SourceId("jf"), "1")
        val kinds = mapOf("jf" to "jellyfin", "em" to "emby")
        val result = serverCopies(current, listOf(copy("em", "9")), { "Media box" }, { kinds[it.value] })
        assertEquals(listOf("Media box", "Media box"), result.map { it.serverName })
        assertEquals(listOf("jellyfin", "emby"), result.map { it.kind })
    }

    @Test
    fun `a Discover page lists every server once, the one found first, none of them current`() {
        val found = MediaRef(SourceId("silo1"), "a")
        val result = availableOn(found, listOf(MediaRef(SourceId("plex1"), "1"), MediaRef(SourceId("silo1"), "a")), { names.getValue(it.value) })
        assertEquals(listOf("Silo", "Home Plex"), result.map { it.serverName })
        assertTrue(result.none { it.current })
    }

    @Test
    fun `a Discover page shows the one server when the catalogue has nothing`() {
        val found = MediaRef(SourceId("plex1"), "1")
        assertEquals(listOf("Home Plex"), availableOn(found, emptyList(), { names.getValue(it.value) }).map { it.serverName })
    }
}
