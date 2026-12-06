// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class TraktHttpException(val code: Int, val retryAfterSeconds: Long?) : IOException("Trakt returned HTTP $code")

internal val TraktJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

internal class TraktResponse(val body: String, val pageCount: Int?)

/** Requests to one Trakt host. Writes are spaced a second apart, the limit per signed-in user. */
internal class TraktHttp(
    private val client: OkHttpClient,
    private val base: HttpUrl,
    private val clientId: String,
    private val userAgent: String,
) {
    private val writes = Mutex()
    private var lastWriteAt = 0L

    suspend fun request(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: String? = null,
        token: String? = null,
    ): TraktResponse {
        val url = base.newBuilder().addPathSegments(path).apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        if (method != "GET") writes.withLock {
            val wait = lastWriteAt + WRITE_INTERVAL_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastWriteAt = System.currentTimeMillis()
        }
        var attempt = 0
        while (true) {
            try {
                return execute(method, url, body, token)
            } catch (e: TraktHttpException) {
                val wait = e.retryAfterSeconds
                if (e.code != 429 || wait == null || wait > MAX_WAIT_S || ++attempt >= MAX_ATTEMPTS) throw e
                delay(wait * 1000)
            }
        }
    }

    private suspend fun execute(method: String, url: HttpUrl, body: String?, token: String?): TraktResponse =
        runInterruptible(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .apply { token?.let { header("Authorization", "Bearer $it") } }
                // OkHttp adds a charset to a string body's type; Trakt wants plain application/json.
                .method(method, body?.toByteArray()?.toRequestBody(JSON))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw TraktHttpException(response.code, response.header("Retry-After")?.toLongOrNull())
                TraktResponse(response.body.string(), response.header("X-Pagination-Page-Count")?.toIntOrNull())
            }
        }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val WRITE_INTERVAL_MS = 1_000L
        const val MAX_ATTEMPTS = 3
        const val MAX_WAIT_S = 15L
    }
}
