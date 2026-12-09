// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.discover.SeerrLogins
import tv.halko.app.provider.SourceConfig

/** Which server each Seerr serves: the keys, the choices, tying by itself, and which Seerr servers a profile uses. */
class SeerrTiesTest {
    private fun jellyfin(name: String, serverId: String, url: String, user: String = "u1") =
        SourceConfig(SourceId("jellyfin:$serverId:$user"), "jellyfin", name, mapOf("serverId" to serverId, "url" to url))

    private fun plex(name: String, machine: String) = SourceConfig(SourceId("plex:$machine"), "plex", name, mapOf("machineId" to machine))

    private fun emby(name: String, serverId: String) = SourceConfig(SourceId("emby:$serverId:u1"), "emby", name, mapOf("serverId" to serverId))

    private val den = jellyfin("Den", "aaa", "http://192.168.1.20:8096/")
    private val box = jellyfin("Media box", "bbb", "http://media-box.local:8096/")

    @Test
    fun `a server's key is its own id, the same in every profile`() {
        assertEquals("jellyfin:aaa", SeerrTies.keyOf(den))
        assertEquals("jellyfin:aaa", SeerrTies.keyOf(jellyfin("Den", "aaa", "http://192.168.1.20:8096/", user = "u2")))
        assertEquals("plex:m1", SeerrTies.keyOf(plex("Lounge", "m1")))
        assertEquals("emby:e1", SeerrTies.keyOf(emby("Attic", "e1")))
        assertNull(SeerrTies.keyOf(SourceConfig(SourceId("silo:1"), "silo", "Silo", emptyMap())))
        assertNull(SeerrTies.keyOf(SourceConfig(SourceId("plex:x"), "plex", "Lounge", emptyMap())))
    }

    @Test
    fun `the choices are the servers of Seerr's kind, each once`() {
        val two = listOf(den, jellyfin("Den", "aaa", "http://192.168.1.20:8096/", user = "u2"), box, plex("Lounge", "m1"))
        assertEquals(listOf("jellyfin:aaa", "jellyfin:bbb"), SeerrTies.choices(SeerrLogins.JELLYFIN, two).map { it.key })
        assertEquals(listOf("plex:m1"), SeerrTies.choices(SeerrLogins.PLEX, two).map { it.key })
        assertEquals(4 - 1, SeerrTies.choices(null, two).size)
    }

    @Test
    fun `the only server of its kind is tied by itself`() {
        val logins = SeerrLogins(SeerrLogins.JELLYFIN)
        assertEquals("jellyfin:aaa", SeerrTies.autoTie(logins, SeerrTies.choices(SeerrLogins.JELLYFIN, listOf(den)), emptySet()))
    }

    @Test
    fun `one already tied to another Seerr leaves the other`() {
        val logins = SeerrLogins(SeerrLogins.JELLYFIN)
        assertEquals("jellyfin:bbb", SeerrTies.autoTie(logins, SeerrTies.choices(SeerrLogins.JELLYFIN, listOf(den, box)), setOf("jellyfin:aaa")))
    }

    @Test
    fun `with two to choose from, the address Seerr's admin gave decides, or the viewer does`() {
        val choices = SeerrTies.choices(SeerrLogins.JELLYFIN, listOf(den, box))
        assertNull(SeerrTies.autoTie(SeerrLogins(SeerrLogins.JELLYFIN), choices, emptySet()))
        assertEquals("jellyfin:bbb", SeerrTies.autoTie(SeerrLogins(SeerrLogins.JELLYFIN, externalHost = "http://media-box.local:8096"), choices, emptySet()))
        assertNull(SeerrTies.autoTie(SeerrLogins(SeerrLogins.JELLYFIN, externalHost = "media.example.org"), choices, emptySet()))
    }

    @Test
    fun `a Seerr of another kind ties to nothing`() {
        assertNull(SeerrTies.autoTie(SeerrLogins(SeerrLogins.PLEX), SeerrTies.choices(null, listOf(den)), emptySet()))
    }

    @Test
    fun `a profile uses the Seerr for its own servers, and any tied to none`() {
        val forDen = SeerrServer("s1", "http://192.168.1.20:5055", SeerrLogins.JELLYFIN, "jellyfin:aaa")
        val forBox = SeerrServer("s2", "http://media-box.local:5055", SeerrLogins.JELLYFIN, "jellyfin:bbb")
        val untied = SeerrServer("s3", "http://attic.local:5055")
        assertEquals(listOf(forDen, untied), SeerrTies.forProfile(listOf(forDen, forBox, untied), listOf(den)))
        assertEquals(listOf(untied), SeerrTies.forProfile(listOf(forDen, forBox, untied), emptyList()))
    }

    @Test
    fun `the list survives being stored, and a damaged one reads as empty`() {
        val list = listOf(SeerrServer("s1", "http://192.168.1.20:5055", SeerrLogins.JELLYFIN, "jellyfin:aaa"), SeerrServer("s2", "http://media-box.local:5055"))
        assertEquals(list, SeerrTies.decode(SeerrTies.encode(list)))
        assertEquals(emptyList<SeerrServer>(), SeerrTies.decode("not json"))
        assertEquals(emptyList<SeerrServer>(), SeerrTies.decode(null))
    }

    @Test
    fun `a new id is not one already taken`() {
        val taken = (1..50).map { SeerrTies.newId(emptyList()) }
        assertEquals(taken.size, taken.toSet().size)
        val id = SeerrTies.newId(taken)
        assert(id !in taken && id.startsWith("s"))
    }
}
