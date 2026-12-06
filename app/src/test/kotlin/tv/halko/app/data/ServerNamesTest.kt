// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SourceKeys

class ServerNamesTest {
    private fun config(kind: String, id: String, name: String, values: Map<String, String> = emptyMap()) =
        SourceConfig(SourceId("$kind:$id"), kind, name, values)

    @Test
    fun `a server is named after itself, else its software, never its address`() {
        assertEquals("Den", ServerNames.defaultName(config("silo", "a", "192.168.1.20 · Sam", mapOf(SourceKeys.SERVER_NAME to "Den"))))
        assertEquals("Silo", ServerNames.defaultName(config("silo", "a", "192.168.1.20 · Sam")))
        assertEquals("Media box", ServerNames.defaultName(config("jellyfin", "a", "192.168.1.20 · Media box", mapOf(SourceKeys.SERVER_NAME to "Media box"))))
        assertEquals("Emby", ServerNames.defaultName(config("emby", "a", "media.example.com · Emby")))
        assertEquals("Upstairs", ServerNames.defaultName(config("plex", "a", "Upstairs")))
    }

    @Test
    fun `a playlist keeps the name typed for it, else its kind`() {
        assertEquals("Sports", ServerNames.defaultName(config("m3u", "a", "Sports", mapOf("url" to "http://tv.example.com/list.m3u"))))
        // Saved before names stopped falling back to the address.
        assertEquals("M3U playlist", ServerNames.defaultName(config("m3u", "a", "tv.example.com", mapOf("url" to "http://tv.example.com/list.m3u"))))
        assertEquals("Xtream Codes", ServerNames.defaultName(config("xtream", "a", "tv.example.com", mapOf("server" to "http://tv.example.com:8080"))))
        assertEquals("Family", ServerNames.defaultName(config("xtream", "a", "Family", mapOf("server" to "http://tv.example.com:8080"))))
    }

    @Test
    fun `a second server of the same name is numbered, and a name the user chose is left alone`() {
        val first = config("silo", "a", "Silo")
        val added = config("silo", "b", "media.example.com · Sam")
        assertEquals(listOf("Silo", "Silo 2"), ServerNames.named(listOf(first, added)).map { it.displayName })
        val renamed = first.copy(values = mapOf(SourceKeys.CUSTOM_NAME to "Den"))
        // The custom name is what's shown, so the saved names don't clash.
        assertEquals(listOf("Silo", "Silo"), ServerNames.named(listOf(renamed, added)).map { it.displayName })
    }

    @Test
    fun `numbers stay with their servers when the order changes`() {
        val one = config("emby", "a", "Emby")
        val two = config("emby", "b", "Emby 2")
        assertEquals(listOf("Emby 2", "Emby"), ServerNames.named(listOf(two, one)).map { it.displayName })
        // A third takes the lowest free number.
        val three = config("emby", "c", "media.example.com · Emby")
        assertEquals(listOf("Emby", "Emby 2", "Emby 3"), ServerNames.named(listOf(one, two, three)).map { it.displayName })
    }

    @Test
    fun `only servers of the same kind are numbered`() {
        // Jellyfin and Emby on one machine often share its name; their logos tell them apart.
        val jellyfin = config("jellyfin", "a", "Media box", mapOf(SourceKeys.SERVER_NAME to "Media box"))
        val emby = config("emby", "b", "Media box", mapOf(SourceKeys.SERVER_NAME to "Media box"))
        assertEquals(listOf("Media box", "Media box"), ServerNames.named(listOf(jellyfin, emby)).map { it.displayName })
    }

    @Test
    fun `a number no longer needed is dropped`() {
        // Numbered while another server of its kind had the name, or by an earlier build across kinds.
        val jellyfin = config("jellyfin", "a", "Media box", mapOf(SourceKeys.SERVER_NAME to "Media box"))
        val emby = config("emby", "b", "Media box 2", mapOf(SourceKeys.SERVER_NAME to "Media box"))
        assertEquals(listOf("Media box", "Media box"), ServerNames.named(listOf(jellyfin, emby)).map { it.displayName })
        assertEquals(listOf("Silo"), ServerNames.named(listOf(config("silo", "c", "Silo 2"))).map { it.displayName })
    }
}
