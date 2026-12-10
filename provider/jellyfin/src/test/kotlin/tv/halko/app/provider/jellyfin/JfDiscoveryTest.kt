// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.FoundServer

class JfDiscoveryTest {
    private val sender = InetAddress.getByName("192.168.1.20")

    private fun read(text: String) = JfDiscovery.read(text, sender)?.server

    @Test
    fun anAnswerGivesTheServersNameAndAddress() {
        assertEquals(
            FoundServer("Den", "http://192.168.1.20:8096/"),
            read("""{"Address":"http://192.168.1.20:8096","Id":"abc","Name":"Den","EndpointAddress":null}"""),
        )
    }

    @Test
    fun aNumberOnlyTheServerCanUseBecomesWhereTheAnswerCameFrom() {
        for (inside in listOf("192.0.2.5", "localhost", "[fd00::2]")) {
            assertEquals("http://192.168.1.20:8096/tv", read("""{"Address":"http://$inside:8096/tv","Name":"Den"}""")?.address)
        }
    }

    @Test
    fun aNameTheServerWasGivenIsKept() {
        assertEquals("https://den.example.com/", read("""{"Address":"https://den.example.com","Name":"Den"}""")?.address)
    }

    @Test
    fun anythingElseIsLeftOut() {
        for (text in listOf("", "hello", "[]", "{}", """{"Address":"ftp://192.168.1.20","Name":"Den"}""", """{"Address":7}""")) {
            assertNull(text, read(text))
        }
    }

    @Test
    fun aNameIsMadeSafeToShow() {
        assertEquals("Den", read("""{"Address":"http://192.168.1.20:8096","Name":" D\u0000e\u202En\n"}""")?.name)
        assertEquals(40, read("""{"Address":"http://192.168.1.20:8096","Name":"${"x".repeat(500)}"}""")?.name?.length)
        assertEquals("192.168.1.20", read("""{"Address":"http://192.168.1.20:8096"}""")?.name)
        assertEquals("http://192.168.1.20:8096/", read("""{"Address":"http://a:b@192.168.1.20:8096/?x=1#y","Name":"Den"}""")?.address)
    }

    /** A server on this machine that answers the question it is asked, from two addresses. */
    private fun <T> withServer(flavour: JfFlavour, block: (JfDiscovery) -> T): T {
        val here = InetAddress.getLoopbackAddress()
        return DatagramSocket(0, here).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val asked = DatagramPacket(ByteArray(100), 100).also { server.receive(it) }
                        if (String(asked.data, 0, asked.length) != "Who is JellyfinServer?") continue
                        // The same server, at two addresses.
                        for (port in listOf(8096, 8097)) {
                            val answer = """{"Address":"http://192.0.2.5:$port","Name":"Den","Id":"abc"}""".toByteArray()
                            server.send(DatagramPacket(answer, answer.size, asked.socketAddress))
                        }
                    }
                }
            }
            block(JfDiscovery(flavour, server.localPort, { listOf(here) }, listenMs = 600))
        }
    }

    @Test
    fun aServerThatAnswersIsFoundOnce() = withServer(JfFlavour.JELLYFIN) { discovery ->
        val found = runBlocking { discovery.find().toList() }
        assertEquals(listOf("Den" to "http://127.0.0.1:8096/"), found.map { it.server.name to it.server.address })
    }

    @Test
    fun theOtherKindOfServerIsntAsked() = withServer(JfFlavour.EMBY) { discovery ->
        assertEquals(emptyList<JfDiscovery.Found>(), runBlocking { discovery.find().toList() })
    }

    @Test
    fun leavingThePageStopsTheSearch() = withServer(JfFlavour.JELLYFIN) { discovery ->
        assertEquals("Den", runBlocking { discovery.find().first() }.server.name)
    }
}
