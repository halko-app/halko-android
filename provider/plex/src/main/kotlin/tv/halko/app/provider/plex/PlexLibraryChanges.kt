// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import tv.halko.app.provider.LibraryChange
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException

/**
 * Library changes from a Plex server's notifications (`/:/websockets/notifications`): `timeline` entries for films
 * (type 1), shows (2) and episodes (4) that finished processing (state 5) or were deleted (state 9).
 */
internal object PlexLibraryChanges {
    private val json = Json { ignoreUnknownKeys = true }
    private val TITLE_TYPES = setOf(1, 2, 4)
    private const val DONE = 5
    private const val DELETED = 9

    fun read(text: String): LibraryChange? {
        val container = runCatching { json.parseToJsonElement(text).jsonObject["NotificationContainer"]?.jsonObject }
            .getOrNull() ?: return null
        if (container["type"]?.jsonPrimitive?.contentOrNull != "timeline") return null
        val entries = (container["TimelineEntry"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it["type"]?.jsonPrimitive?.intOrNull in TITLE_TYPES }
            .mapNotNull { it["state"]?.jsonPrimitive?.intOrNull }
        return when {
            DELETED in entries -> LibraryChange.REMOVED
            DONE in entries -> LibraryChange.ADDED
            else -> null
        }
    }

    fun listen(http: PlexHttp, base: suspend () -> HttpUrl, token: () -> String): Flow<LibraryChange> = callbackFlow {
        val url = base().newBuilder().encodedPath("/:/websockets/notifications").build()
        val socket = http.webSocket(url, token(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                read(text)?.let { trySend(it) }
            }

            // The server ending the connection (a restart): answer its close, or the socket stays half open and the
            // flow never ends, so the catalogue would take a silent server for a live one.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(IOException("Plex notifications dropped", t))
            }
        })
        awaitClose { socket.close(1000, null) }
    }
}
