// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import tv.halko.app.provider.HostContext
import tv.halko.app.provider.decodeReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

internal const val PLEX_PRODUCT = "Halko"

class PlexHttpException(val code: Int, path: String) : IOException("Plex returned HTTP $code for $path")

/** Thin HTTP layer that adds the X-Plex-* identity headers Plex expects on every call. */
internal class PlexHttp(
    private val client: OkHttpClient,
    private val host: HostContext,
) {
    private val probeClient: OkHttpClient = client.newBuilder()
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    val clientId: String get() = host.clientId

    fun identityHeaders(token: String?): Headers = Headers.Builder().apply {
        add("Accept", "application/json")
        add("X-Plex-Product", PLEX_PRODUCT)
        add("X-Plex-Version", host.appVersion)
        add("X-Plex-Client-Identifier", host.clientId)
        add("X-Plex-Platform", "Android")
        add("X-Plex-Device", if (host.isTelevision) "Android TV" else "Android")
        // Device names are user-chosen and may contain non-ASCII characters.
        addUnsafeNonAscii("X-Plex-Device-Name", host.deviceName)
        if (token != null) add("X-Plex-Token", token)
    }.build()

    /** Opens the server's notification connection (see [PlexLibraryChanges]). */
    fun webSocket(url: HttpUrl, token: String?, listener: okhttp3.WebSocketListener): okhttp3.WebSocket =
        client.newWebSocket(Request.Builder().url(url).headers(identityHeaders(token)).build(), listener)

    /** A GET; [limitMs] above 0 bounds the whole call, for one that is waited on before anything can show. */
    suspend fun get(url: HttpUrl, token: String?, limitMs: Long = 0): String = execute(
        if (limitMs > 0) client.newBuilder().callTimeout(limitMs, TimeUnit.MILLISECONDS).build() else client,
        Request.Builder().url(url).headers(identityHeaders(token)).get().build(),
    )

    suspend fun put(url: HttpUrl, token: String?): String =
        execute(client, Request.Builder().url(url).headers(identityHeaders(token)).put(ByteArray(0).toRequestBody()).build())

    suspend fun post(url: HttpUrl, token: String?): String =
        execute(client, Request.Builder().url(url).headers(identityHeaders(token)).post(ByteArray(0).toRequestBody()).build())

    /** True when [url] answers 2xx within the probe timeout. */
    suspend fun ping(url: HttpUrl, token: String?): Boolean = try {
        execute(probeClient, Request.Builder().url(url).headers(identityHeaders(token)).get().build())
        true
    } catch (e: IOException) {
        false
    }

    /** Every device on the account, with connection candidates and per-server tokens. */
    suspend fun resources(accountToken: String): List<PlexResource> {
        val url = "https://clients.plex.tv/api/v2/resources".toHttpUrl().newBuilder()
            .addQueryParameter("includeHttps", "1")
            .addQueryParameter("includeRelay", "1")
            .build()
        return PlexJson.decodeReply(ListSerializer(PlexResource.serializer()), get(url, accountToken), "Plex")
    }

    private suspend fun execute(client: OkHttpClient, request: Request): String =
        runInterruptible(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw PlexHttpException(response.code, request.url.encodedPath)
                response.body.string()
            }
        }
}
