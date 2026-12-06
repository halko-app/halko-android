// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Helpers for a server address someone pasted. A browser address often carries more than the server's own address
 * (`/web/index.html#/home`), but a server can also sit legitimately behind a folder (`/jellyfin`). So a provider tries
 * the pasted path first, then each shorter one, and keeps the first the server answers at.
 */
object ServerAddress {
    /** Paths to try for [encodedPath], longest first, ending at the root: `/a/b` gives `/a/b`, `/a`, `/`. */
    fun pathsToTry(encodedPath: String): List<String> {
        val segments = encodedPath.split('/').filter { it.isNotEmpty() }
        return (segments.size downTo 1).map { n -> "/" + segments.take(n).joinToString("/") } + "/"
    }

    /** True when the host itself didn't answer, so a shorter path can't help. */
    fun isUnreachable(e: Throwable): Boolean =
        e is ConnectException || e is UnknownHostException || e is SocketTimeoutException || e is NoRouteToHostException
}
