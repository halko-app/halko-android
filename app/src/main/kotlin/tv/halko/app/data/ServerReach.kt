// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tv.halko.app.core.model.SourceId

/**
 * Which servers can't be reached just now, learnt from what the app already asks them: a server that refused the
 * connection, or didn't take it in time, is offline until it next answers. Only a failed connection counts. A server
 * that answers with an error, or is slow to send, is there.
 */
class ServerReach {
    enum class Why {
        /** The connection was refused or never made: the server is switched off, asleep or not on this network. */
        OFFLINE,

        /** Connected, then nothing came back in time. */
        NOT_ANSWERING,
    }

    private val _offline = MutableStateFlow<Set<SourceId>>(emptySet())

    /** The servers whose last request couldn't connect. */
    val offline: StateFlow<Set<SourceId>> = _offline.asStateFlow()

    /** [source] answered a request. */
    fun answered(source: SourceId) {
        if (source in _offline.value) _offline.update { it - source }
    }

    /** Notes why asking [source] failed with [error]; null when the server was reached. */
    fun failed(source: SourceId, error: Throwable): Why? {
        val why = why(error)
        if (why == Why.OFFLINE) _offline.update { it + source }
        return why
    }

    companion object {
        /** The side menu's line for the servers [names] that are offline: "Den is offline"; null when there are none. */
        fun statusLine(names: List<String>): String? = when (names.size) {
            0 -> null
            1 -> "${names[0]} is offline"
            2 -> "${names[0]} and ${names[1]} are offline"
            else -> "${names.size} servers are offline"
        }

        /** Why [error] means the server wasn't reached, looking through its causes; null when it was reached. */
        fun why(error: Throwable): Why? {
            var e: Throwable? = error
            var depth = 0
            while (e != null && depth < MAX_DEPTH) {
                when (e) {
                    is java.net.ConnectException,
                    is java.net.NoRouteToHostException,
                    is java.net.UnknownHostException,
                    is java.net.PortUnreachableException,
                    -> return Why.OFFLINE
                    // A connect timeout says so ("failed to connect to …", "connect timed out"); a read timeout doesn't.
                    is java.net.SocketTimeoutException ->
                        return if (e.message.orEmpty().contains("connect", ignoreCase = true)) Why.OFFLINE else Why.NOT_ANSWERING
                    // A whole call that ran out of time.
                    is java.io.InterruptedIOException -> if (e.message == "timeout") return Why.NOT_ANSWERING
                }
                e = e.cause?.takeIf { it !== e }
                depth++
            }
            return null
        }

        private const val MAX_DEPTH = 8
    }
}
