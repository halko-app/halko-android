// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class IptvHttpException(val code: Int, url: String) : IOException("HTTP $code for $url")

/** Fetches playlists and guides with the user-configurable User-Agent many providers check. */
internal class IptvHttp(
    private val client: OkHttpClient,
    private val userAgent: String?,
    private val defaultUserAgent: () -> String = { IptvUserAgents.DEFAULT },
) {

    suspend fun text(url: String): String = open(url) { it.body.string() }

    /** Streams the body to [read] on an IO thread; the response is closed afterwards. */
    suspend fun <T> open(url: String, read: (Response) -> T): T = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply {
            header("User-Agent", IptvUserAgents.resolve(userAgent, defaultUserAgent()))
        }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IptvHttpException(response.code, redact(url))
            read(response)
        }
    }

    companion object {
        /** Keeps credentials out of exception messages and logs. */
        fun redact(url: String): String =
            url.replace(Regex("""(password|username)=[^&]*"""), "$1=***")
                .replace(Regex("""/(live|movie|series|timeshift)/[^/]+/[^/]+/"""), "/$1/***/***/")
    }
}
