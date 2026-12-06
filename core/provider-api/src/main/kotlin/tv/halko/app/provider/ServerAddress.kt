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

    /**
     * What to tell someone whose pasted address was cut back before it worked, or null when only the scheme, port,
     * query or a trailing slash differ. [entered] is what they typed; [saved] is the address now stored.
     */
    fun shortenedNote(entered: String, saved: String): String? {
        fun path(address: String): String {
            val noScheme = address.trim().substringAfter("://")
            val afterHost = if ('/' in noScheme) "/" + noScheme.substringAfter('/') else ""
            return afterHost.substringBefore('#').substringBefore('?').trimEnd('/').removeSuffix("/emby")
        }
        val enteredPath = path(entered)
        val savedPath = path(saved)
        if (enteredPath == savedPath || !enteredPath.startsWith(savedPath)) return null
        return "The address you entered didn't answer, so Halko saved ${saved.trimEnd('/')} instead."
    }

    /** [shortenedNote] for a sign-in: the address typed in the form against the one now saved. Null when not shortened. */
    fun noteFor(entered: String?, saved: List<SourceConfig>): String? {
        val typed = entered?.takeIf { it.isNotBlank() } ?: return null
        val address = saved.firstNotNullOfOrNull { it.values["url"] } ?: return null
        return shortenedNote(typed, address)
    }

    /** True when the host itself didn't answer, so a shorter path can't help. */
    fun isUnreachable(e: Throwable): Boolean =
        e is ConnectException || e is UnknownHostException || e is SocketTimeoutException || e is NoRouteToHostException
}
