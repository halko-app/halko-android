// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.provider.LibraryChange
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.Timer
import kotlin.concurrent.fixedRateTimer

/**
 * Library changes from a Jellyfin or Emby server's live connection: it sends `LibraryChanged` when titles are added,
 * changed or removed, and asks for a `KeepAlive` every so often (`ForceKeepAlive`, in seconds) to keep it open.
 */
internal object JfLibraryChanges {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(text: String): LibraryChange? {
        val message = parse(text) ?: return null
        if (message["MessageType"]?.jsonPrimitive?.content != "LibraryChanged") return null
        val data = message["Data"] as? JsonObject ?: return null
        fun any(key: String) = (data[key] as? JsonArray)?.isNotEmpty() == true
        return when {
            any("ItemsRemoved") || any("FoldersRemovedFrom") -> LibraryChange.REMOVED
            any("ItemsAdded") || any("ItemsUpdated") || any("FoldersAddedTo") -> LibraryChange.ADDED
            else -> null
        }
    }

    /** The keep-alive period the server asked for, from a `ForceKeepAlive` message. */
    fun keepAliveSeconds(text: String): Int? {
        val message = parse(text) ?: return null
        if (message["MessageType"]?.jsonPrimitive?.content != "ForceKeepAlive") return null
        return message["Data"]?.jsonPrimitive?.intOrNull
    }

    /** Jellyfin listens at `<server>/socket`; Emby at `/embywebsocket` beside its `/emby` path. */
    fun socketBase(base: String, flavour: JfFlavour): String {
        val root = base.trimEnd('/')
        return when (flavour) {
            JfFlavour.EMBY -> root.removeSuffix("/emby") + "/embywebsocket"
            JfFlavour.JELLYFIN -> "$root/socket"
        }
    }

    fun listen(http: JellyfinHttp): Flow<LibraryChange> = callbackFlow {
        val url = socketBase(http.base.toString(), http.flavour).toHttpUrl().newBuilder()
            .addQueryParameter("api_key", http.token)
            .addQueryParameter("deviceId", http.deviceId)
            .build()
        var keepAlive: Timer? = null
        var closed = false
        val lock = Any()
        val socket = http.webSocket(url, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                read(text)?.let { trySend(it) }
                keepAliveSeconds(text)?.takeIf { it > 0 }?.let { seconds ->
                    // Under the lock: a message that arrives as the screen closes must not start a timer nothing ends.
                    synchronized(lock) {
                        if (closed) return@let
                        keepAlive?.cancel()
                        // Half the server's period, as its own web app does.
                        val period = seconds * 1000L / 2
                        keepAlive = fixedRateTimer("halko-jf-keepalive", daemon = true, initialDelay = period, period = period) {
                            webSocket.send("""{"MessageType":"KeepAlive"}""")
                        }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(IOException("${http.flavour.label} live connection dropped", t))
            }
        })
        awaitClose {
            synchronized(lock) {
                closed = true
                keepAlive?.cancel()
            }
            socket.close(1000, null)
        }
    }

    private fun parse(text: String): JsonObject? = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
}
