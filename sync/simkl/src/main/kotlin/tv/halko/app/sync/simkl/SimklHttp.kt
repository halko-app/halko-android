// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.simkl

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** [error] is Simkl's short error name, when the body carries one. */
class SimklHttpException(val code: Int, val error: String?) : IOException("Simkl returned HTTP $code")

internal val SimklJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** What identifies the app on every request. */
data class SimklApp(val clientId: String, val version: String) {
    val userAgent get() = "Halko/$version"
}

/** Requests to api.simkl.com. Writes are spaced a second apart, Simkl's limit. */
internal class SimklHttp(private val client: OkHttpClient, private val base: HttpUrl, private val app: SimklApp) {
    private val writes = Mutex()
    private var lastWriteAt = 0L

    suspend fun request(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: String? = null,
        token: String? = null,
    ): String {
        val url = base.newBuilder().addPathSegments(path).apply {
            addQueryParameter("client_id", app.clientId)
            addQueryParameter("app-name", "halko")
            addQueryParameter("app-version", app.version)
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        if (method != "GET") writes.withLock {
            val wait = lastWriteAt + WRITE_INTERVAL_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastWriteAt = System.currentTimeMillis()
        }
        return runInterruptible(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", app.userAgent)
                .apply { token?.let { header("Authorization", "Bearer $it") } }
                .method(method, body?.toByteArray()?.toRequestBody(JSON))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) throw SimklHttpException(response.code, errorName(text))
                text
            }
        }
    }

    private fun errorName(body: String): String? = runCatching {
        ((SimklJson.parseToJsonElement(body) as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull
    }.getOrNull()

    private companion object {
        val JSON = "application/json".toMediaType()
        const val WRITE_INTERVAL_MS = 1_000L
    }
}
