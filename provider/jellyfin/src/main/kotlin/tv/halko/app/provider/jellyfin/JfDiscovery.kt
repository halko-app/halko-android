// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.halko.app.provider.FoundServer

/**
 * Finds Jellyfin or Emby servers on the home network: one question to everything on it, which those servers answer with
 * their name and address. Anything there can answer, so what comes back is only ever offered, never signed in to.
 */
internal class JfDiscovery(
    private val flavour: JfFlavour,
    private val port: Int = PORT,
    private val targets: () -> List<InetAddress> = ::everyone,
    private val listenMs: Long = LISTEN_MS,
) {
    @Serializable
    private data class Answer(@SerialName("Address") val address: String? = null, @SerialName("Name") val name: String? = null, @SerialName("Id") val id: String? = null)

    /** A server's answer: which server it says it is, and what to offer. */
    data class Found(val id: String?, val server: FoundServer)

    /** The servers that answer, each once, as they do. It ends by itself after a few seconds. */
    fun find(): Flow<Found> = flow {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = TURN_MS
            val question = flavour.question.toByteArray()
            val seen = HashSet<String>()
            val start = System.nanoTime()
            var asked = 0
            while (seen.size < MOST) {
                currentCoroutineContext().ensureActive()
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                if (elapsed >= listenMs) break
                // Asked again: nothing says when a question or its answer is lost.
                if (asked < ASK_AT_MS.size && elapsed >= ASK_AT_MS[asked]) {
                    asked++
                    for (target in targets()) {
                        try {
                            socket.send(DatagramPacket(question, question.size, target, port))
                        } catch (e: IOException) {
                            // That network won't take it; another may.
                        }
                    }
                }
                val packet = DatagramPacket(ByteArray(MAX_ANSWER), MAX_ANSWER)
                try {
                    socket.receive(packet)
                } catch (e: SocketTimeoutException) {
                    continue
                }
                val found = read(String(packet.data, 0, packet.length), packet.address) ?: continue
                // One on two networks answers from both.
                if (seen.add(found.id ?: found.server.address)) emit(found)
            }
        }
    }.catch { e ->
        // Some devices refuse to list their networks; the address can always be typed.
        if (e !is Exception) throw e
    }.flowOn(Dispatchers.IO)

    companion object {
        private const val PORT = 7359
        private const val LISTEN_MS = 6_000L
        private const val TURN_MS = 250
        private const val MAX_ANSWER = 4_096
        private const val MAX_NAME = 40
        private const val MOST = 10
        private val ASK_AT_MS = longArrayOf(0, 1_500, 3_000)

        private val JfFlavour.question: String
            get() = when (this) {
                JfFlavour.JELLYFIN -> "Who is JellyfinServer?"
                JfFlavour.EMBY -> "who is EmbyServer?"
            }

        /** Everything on the networks this device is on. */
        private fun everyone(): List<InetAddress> = buildSet {
            add(InetAddress.getByName("255.255.255.255"))
            for (network in NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
                if (network.isUp && !network.isLoopback) network.interfaceAddresses.mapNotNullTo(this) { it.broadcast }
            }
        }.toList()

        /** What [text], from [sender], says; null when it isn't a server's answer. */
        fun read(text: String, sender: InetAddress): Found? {
            val answer = try {
                JfJson.decodeFromString(Answer.serializer(), text)
            } catch (e: SerializationException) {
                return null
            }
            val said = answer.address?.trim()?.toHttpUrlOrNull() ?: return null
            // A server in a container, or on several networks, can give a number only it can use; a name was chosen.
            val here = sender.hostAddress?.substringBefore('%')
            val isNumber = said.host == "localhost" || ':' in said.host || said.host.all { it.isDigit() || it == '.' }
            val address = (if (isNumber && here != null) said.newBuilder().host(here) else said.newBuilder())
                .username("").password("").query(null).fragment(null).build()
            val name = answer.name.orEmpty().filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim().take(MAX_NAME)
            return Found(answer.id?.takeIf { it.isNotBlank() }, FoundServer(name.ifEmpty { address.host }, address.toString()))
        }
    }
}
