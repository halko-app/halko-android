// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.ByteString.Companion.decodeHex
import tv.halko.app.provider.unreadableReply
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
        private val BOM = "efbbbf".decodeHex()
        private val WIDE_BOMS = listOf("feff".decodeHex(), "fffe".decodeHex(), "0000feff".decodeHex())

        /**
         * Decodes a JSON list as it arrives, so a provider's whole channel list isn't held as text beside the
         * objects made from it. A body in another character set is read as text first. A reply that isn't such a list
         * (a refused account answers with its details, password included) fails without being quoted.
         */
        fun <T> decodeList(body: ResponseBody, item: KSerializer<T>, json: Json): List<T> =
            try {
                readList(body, item, json)
            } catch (e: IllegalArgumentException) {
                throw unreadableReply("The provider")
            }

        @OptIn(ExperimentalSerializationApi::class)
        private fun <T> readList(body: ResponseBody, item: KSerializer<T>, json: Json): List<T> {
            val charset = body.contentType()?.charset()
            if (charset != null && charset != Charsets.UTF_8) return json.decodeFromString(ListSerializer(item), body.string())
            val source = body.source()
            // A UTF-16 or UTF-32 mark: string() reads those, the streaming decoder doesn't.
            if (WIDE_BOMS.any { source.rangeEquals(0, it) }) return json.decodeFromString(ListSerializer(item), body.string())
            if (source.rangeEquals(0, BOM)) source.skip(BOM.size.toLong())
            return json.decodeFromStream(ListSerializer(item), source.inputStream())
        }

        /** Keeps credentials out of exception messages and logs. */
        fun redact(url: String): String =
            url.replace(Regex("""(password|username)=[^&]*"""), "$1=***")
                .replace(Regex("""/(live|movie|series|timeshift)/[^/]+/[^/]+/"""), "/$1/***/***/")
    }
}
