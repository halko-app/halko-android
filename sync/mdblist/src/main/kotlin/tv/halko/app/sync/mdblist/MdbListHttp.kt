// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Requests to api.mdblist.com with the API key as the `apikey` query parameter, paced to about one a second: the free
 * tier allows 1,000 requests a day plus a short-window limit.
 */
internal class MdbListHttp(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val baseUrl: HttpUrl,
) {
    private val pace = Mutex()
    private var lastRequestAt = 0L

    suspend fun request(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: String? = null,
    ): String {
        val url = baseUrl.newBuilder().addPathSegments(path).apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("apikey", apiKey)
        }.build()
        repeat(MAX_ATTEMPTS) { attempt ->
            pace.withLock {
                val wait = lastRequestAt + MIN_INTERVAL_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                lastRequestAt = System.currentTimeMillis()
            }
            try {
                return execute(method, url, body)
            } catch (e: MdbListHttpException) {
                val retryAfter = e.retryAfterSeconds
                // Short rate limits are retried in place; anything longer is the caller's to schedule.
                if (e.code == 429 && retryAfter != null && retryAfter <= 15 && attempt < MAX_ATTEMPTS - 1) {
                    delay(retryAfter * 1000)
                } else {
                    throw e
                }
            }
        }
        error("unreachable")
    }

    private suspend fun execute(method: String, url: HttpUrl, body: String?): String = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // Never include the URL: it carries the API key.
                throw MdbListHttpException(response.code, response.header("Retry-After")?.toLongOrNull())
            }
            response.body.string()
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val MIN_INTERVAL_MS = 1_000L
        const val MAX_ATTEMPTS = 3
    }
}
