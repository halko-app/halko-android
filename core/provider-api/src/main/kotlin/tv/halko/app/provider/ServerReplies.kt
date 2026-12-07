// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * Reads a server's JSON [body]. A reply that doesn't fit becomes [unreadableReply]: the parser's own message quotes the
 * reply, which can hold a user name, a password or a token, and error messages reach the screen and the logs. The
 * parser's exception is left out of it for the same reason.
 */
fun <T> Json.decodeReply(deserializer: DeserializationStrategy<T>, body: String, server: String = "The server"): T =
    try {
        decodeFromString(deserializer, body)
    } catch (e: IllegalArgumentException) {
        throw unreadableReply(server)
    }

/** The failure for a reply that couldn't be read. It never carries the reply. */
fun unreadableReply(server: String = "The server"): IOException = IOException("$server sent a reply Halko can't read.")
