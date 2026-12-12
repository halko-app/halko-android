// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.provider.RemoteCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.random.Random
import tv.halko.app.provider.runCatchingCancellable

@Serializable
internal data class ControlCapabilities(val available: Boolean = false, val protocol: String = "")

@Serializable
internal data class ControlTicketBody(val installationId: String? = null)

@Serializable
internal data class ControlTicket(val ticket: String = "", val protocol: String = "")

@Serializable
internal data class ControlFrame(
    val type: String = "",
    val commandId: String = "",
    val sessionId: String = "",
    val name: String = "",
    val reason: String? = null,
    val payload: JsonObject? = null,
)

@Serializable
internal data class ControlHello(
    val type: String = "hello",
    val sessionId: String,
    val client: ControlClient,
    val capabilities: ControlCommands,
)

@Serializable
internal data class ControlClient(val name: String, val version: String)

@Serializable
internal data class ControlCommands(val commands: List<String>)

@Serializable
internal data class ControlReply(
    val type: String,
    val commandId: String,
    val sessionId: String,
    val status: String,
)

/**
 * The playback's realtime control lane (Silo's owner-bound playback control socket): commands an administrator
 * or the server sends to this playback arrive here. One connection per playback; it is renewed when the server
 * ends it (every few hours, or when the access token it was opened under expires) and stops for good when the
 * session has ended or the sign-in was revoked.
 */
internal class SiloControl(
    private val http: SiloHttp,
    private val sessionId: String,
    private val installationId: String?,
) {
    private sealed interface Event {
        data object Open : Event
        data class Text(val text: String) : Event
        data class Closed(val code: Int) : Event
    }

    /** What one connection ended with: reconnect after [waitMs], or not at all. */
    private data class Outcome(val again: Boolean, val waitMs: Long? = null, val reachedHello: Boolean = false)

    suspend fun run(handle: suspend (RemoteCommand) -> Boolean) {
        val protocol = runCatching {
            http.get(CAPABILITIES, emptyMap(), ControlCapabilities.serializer())
        }.getOrNull()?.takeIf { it.available && it.protocol.isNotEmpty() }?.protocol ?: return
        var backoff = MIN_BACKOFF_MS
        while (true) {
            val outcome = try {
                connect(protocol, handle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SiloHttpException) {
                // A session that ended, belongs to someone else or another installation, won't come back.
                if (e.code in FINAL_MINT_CODES) return
                Outcome(again = true)
            } catch (e: SiloSignInEnded) {
                return // a revoked sign-in won't come back by trying again
            } catch (e: Exception) {
                Outcome(again = true)
            }
            if (!outcome.again) return
            if (outcome.reachedHello) backoff = MIN_BACKOFF_MS
            val wait = outcome.waitMs ?: (backoff - Random.nextLong(backoff / 2 + 1))
            delay(wait)
            if (outcome.waitMs == null) backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private suspend fun connect(protocol: String, handle: suspend (RemoteCommand) -> Boolean): Outcome {
        val ticket = http.post(
            "/api/v2/playback/sessions/$sessionId/control/ws-ticket",
            SiloJson.encodeToString(ControlTicketBody.serializer(), ControlTicketBody(installationId)),
            ControlTicket.serializer(),
        )
        val events = Channel<Event>(Channel.UNLIMITED)
        val socket = http.webSocket(
            "/api/v2/playback/sessions/$sessionId/control/ws",
            listOf(ticket.protocol.ifEmpty { protocol }, "silo.ticket.${ticket.ticket}"),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { events.trySend(Event.Open) }
                override fun onMessage(webSocket: WebSocket, text: String) { events.trySend(Event.Text(text)) }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    events.trySend(Event.Closed(code))
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { events.trySend(Event.Closed(code)) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // A refused upgrade: 404 / 403 / 409 mean this lane is gone; anything else is worth retrying.
                    events.trySend(Event.Closed(response?.code?.let { HTTP_CLOSE + it } ?: ABNORMAL))
                }
            },
        )
        var opened = false
        try {
            for (event in events) when (event) {
                Event.Open -> {
                    opened = true
                    socket.send(SiloJson.encodeToString(ControlHello.serializer(), hello()))
                }
                is Event.Text -> {
                    val frame = runCatching { SiloJson.decodeFromString(ControlFrame.serializer(), event.text) }.getOrNull() ?: continue
                    if (frame.type != "command" || frame.commandId.isEmpty() || frame.sessionId != sessionId) continue
                    socket.send(reply("ack", frame, "accepted"))
                    val command = command(frame)
                    val done = command != null && runCatchingCancellable { handle(command) }.getOrDefault(false)
                    socket.send(reply("result", frame, if (done) "completed" else "rejected"))
                    // A completed stop ends the session on the server; nothing more will come.
                    if (done && command is RemoteCommand.Stop) {
                        socket.close(1000, null)
                        return Outcome(again = false)
                    }
                }
                is Event.Closed -> return outcome(event.code, opened)
            }
        } finally {
            socket.cancel()
        }
        return Outcome(again = true, reachedHello = opened)
    }

    private fun hello() = ControlHello(
        sessionId = sessionId,
        client = ControlClient("Halko", http.appVersion.ifBlank { "1" }),
        capabilities = ControlCommands(SUPPORTED),
    )

    private fun reply(type: String, frame: ControlFrame, status: String) =
        SiloJson.encodeToString(ControlReply.serializer(), ControlReply(type, frame.commandId, sessionId, status))

    companion object {
        private const val CAPABILITIES = "/api/v2/playback/sessions/control/capabilities"
        private const val MIN_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val ABNORMAL = 1006
        private const val HTTP_CLOSE = 100_000
        private val FINAL_MINT_CODES = setOf(403, 404, 409, 410)

        /** The commands Halko carries out; others are answered "rejected". */
        val SUPPORTED = listOf("pause", "unpause", "play_pause", "stop", "terminate", "display_message", "server_restarting", "server_shutting_down")

        fun command(frame: ControlFrame): RemoteCommand? {
            fun field(key: String) = frame.payload?.get(key)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }?.takeIf { it.isNotBlank() }
            return when (frame.name) {
                "pause" -> RemoteCommand.Pause
                "unpause" -> RemoteCommand.Resume
                "play_pause" -> RemoteCommand.TogglePause
                "stop", "terminate" -> RemoteCommand.Stop(frame.reason?.takeIf { it.isNotBlank() })
                "display_message" -> field("message")?.let { RemoteCommand.Message(field("title"), it) }
                "server_restarting", "server_shutting_down" -> RemoteCommand.Message(
                    field("title") ?: "Server restarting",
                    field("message") ?: "The server is restarting. Playback may pause for a moment.",
                )
                else -> null
            }
        }

        /** How to carry on after the socket closed with [code] (see Silo's realtime close codes). */
        private fun outcome(code: Int, reachedHello: Boolean): Outcome = when (code) {
            4002 -> Outcome(again = false)
            4001, 4003 -> Outcome(again = true, waitMs = 0, reachedHello = reachedHello)
            4004 -> Outcome(again = true, waitMs = 5_000, reachedHello = reachedHello)
            HTTP_CLOSE + 403, HTTP_CLOSE + 404, HTTP_CLOSE + 409, HTTP_CLOSE + 410 -> Outcome(again = false)
            else -> Outcome(again = true, reachedHello = reachedHello)
        }
    }
}
