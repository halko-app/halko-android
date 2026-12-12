// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.RequestPaths
import tv.halko.app.provider.ServerRefusal
import tv.halko.app.provider.decodeReply

class SiloHttpException(val code: Int, path: String, problem: SiloProblem? = null, retryAfterMs: Long? = null) : ServerRefusal(
    kind = problem?.kind ?: ServerRefusal.Kind.OTHER,
    message = problem?.detail ?: "Silo returned HTTP $code for $path",
    detail = problem?.detail,
    retryAfterMs = retryAfterMs,
    temporary = code == 408 || code == 429 || code >= 500,
)

/** An RFC 9457 problem body. Silo names the reason in the last part of `type`; its words are never parsed. */
data class SiloProblem(val name: String, val detail: String?) {
    val kind: ServerRefusal.Kind
        get() = when (name) {
            "playback_session_ended" -> ServerRefusal.Kind.SESSION_ENDED
            "playback_session_paused_timeout" -> ServerRefusal.Kind.PAUSED_TOO_LONG
            "client_upgrade_required" -> ServerRefusal.Kind.UPDATE_NEEDED
            "profile_verification_required" -> ServerRefusal.Kind.PROFILE_PIN
            "capability_disabled", "capability_not_configured" -> ServerRefusal.Kind.FEATURE_OFF
            else -> ServerRefusal.Kind.OTHER
        }

    companion object {
        /** Null when [body] isn't a problem document. */
        fun parse(body: String): SiloProblem? = runCatching {
            val json = Json.parseToJsonElement(body).jsonObject
            val type = json["type"]?.jsonPrimitive?.contentOrNull ?: return null
            SiloProblem(type.trimEnd('/').substringAfterLast('/'), json["detail"]?.jsonPrimitive?.contentOrNull?.take(300))
        }.getOrNull()
    }
}

/** The server refused the refresh token: the sign-in is gone until the server is added again. */
internal class SiloSignInEnded(cause: Throwable) :
    ProviderException("Your Silo sign-in has expired. Remove the server and add it again.", cause)

/** Credentials for one Silo account/profile. Refresh tokens rotate, so updates are persisted via [onRotate]. */
internal class SiloCredentials(
    @Volatile var accessToken: String,
    @Volatile var refreshToken: String,
    val profileId: String?,
    val onRotate: suspend (Tokens) -> Unit,
    /** Proof for a PIN-locked profile, from /profiles/{id}/verify-pin. */
    val profileToken: String? = null,
)

/**
 * HTTP for one Silo server. Adds the device and profile headers Silo expects and,
 * on a 401, refreshes the session once and retries.
 */
internal class SiloHttp(
    private val client: OkHttpClient,
    private val host: HostContext,
    val base: HttpUrl,
    private val credentials: SiloCredentials? = null,
    /** Whether a refused sign-in is renewed; not while asking whether an address is the same server. */
    private val renews: Boolean = true,
) {
    private val refreshLock = Mutex()

    val profileId: String? get() = credentials?.profileId

    val appVersion: String get() = host.appVersion

    /** For sockets: no read timeout, and pings so a dead connection is noticed. */
    private val socketClient by lazy {
        client.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).pingInterval(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    /**
     * Opens a WebSocket at [path] offering [protocols] in order. Silo's sockets take their credential as a protocol,
     * never in the URL or a header, so no bearer token is sent.
     */
    fun webSocket(path: String, protocols: List<String>, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val request = Request.Builder().url(url(path)).headers(headers(null))
            .header("Sec-WebSocket-Protocol", protocols.joinToString(", ")).build()
        return socketClient.newWebSocket(request, listener)
    }

    /** Silo may return media URLs relative to the server; v3 documents API paths without the /api/v2 prefix. */
    fun absolute(url: String): String {
        val prefix = base.encodedPath.trimEnd('/')
        val resolved = when {
            url.startsWith("http://") || url.startsWith("https://") -> return url
            url.startsWith("/api/") -> base.resolve(prefix + url)
            url.startsWith("/") -> base.resolve("$prefix/api/v2$url")
            else -> base.resolve(url)
        }
        return resolved?.toString() ?: url
    }

    fun url(path: String, params: Map<String, String> = emptyMap()): HttpUrl =
        base.newBuilder().encodedPath(base.encodedPath.trimEnd('/') + RequestPaths.checked(path)).apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

    suspend fun <T> get(path: String, params: Map<String, String>, deserializer: DeserializationStrategy<T>): T =
        SiloJson.decodeReply(deserializer, call("GET", url(path, artworkParams(path) + params), null), SERVER)

    private val sizes = tv.halko.app.provider.ArtworkSizes(host.screenWidthPx)
    private val artworkLock = Mutex()

    /** Width parameters by name, once the server has said it takes them; empty on servers that don't. */
    @Volatile private var artworkWidths: Map<String, String>? = null

    /**
     * Artwork widths for this screen on the reads that return artwork. Servers that don't list them under
     * images/capabilities reject unknown parameters, so they're only sent once the server has listed them.
     */
    private suspend fun artworkParams(path: String): Map<String, String> {
        if (credentials == null || ARTWORK_PATHS.none { it.matches(path) }) return emptyMap()
        artworkWidths?.let { return it }
        return artworkLock.withLock {
            artworkWidths ?: run {
                val caps = try {
                    SiloJson.decodeReply(
                        ImageCapabilities.serializer(),
                        call("GET", url("/api/v2/images/capabilities"), null),
                        SERVER,
                    )
                } catch (e: SiloHttpException) {
                    ImageCapabilities() // an older server: keep its default sizes
                } catch (e: IOException) {
                    return@withLock emptyMap() // offline: ask again next time
                }
                caps.slotWidthParams.mapNotNull { (slot, param) ->
                    val width = when (slot) {
                        "poster" -> sizes.posterWidth
                        "backdrop" -> sizes.backdropWidth
                        "logo" -> sizes.logoWidth
                        "still" -> sizes.thumbWidth
                        "photo" -> sizes.photoWidth
                        else -> return@mapNotNull null
                    }
                    param to width.toString()
                }.toMap().also { artworkWidths = it }
            }
        }
    }

    suspend fun <T> post(path: String, json: String?, deserializer: DeserializationStrategy<T>): T =
        SiloJson.decodeReply(deserializer, call("POST", url(path), json), SERVER)

    suspend fun send(method: String, path: String, json: String? = null) {
        call(method, url(path), json)
    }

    private suspend fun call(method: String, url: HttpUrl, json: String?): String {
        val token = credentials?.accessToken
        try {
            return execute(method, url, json, token)
        } catch (e: SiloHttpException) {
            if (e.code != 401 || credentials == null || !renews) throw e
        }
        refresh(staleToken = token)
        return execute(method, url, json, credentials.accessToken)
    }

    private suspend fun refresh(staleToken: String?) = refreshLock.withLock {
        val creds = credentials ?: return@withLock
        if (creds.accessToken != staleToken) return@withLock // another call already refreshed
        val body = SiloJson.encodeToString(RefreshBody.serializer(), RefreshBody(creds.refreshToken))
        val fresh = try {
            SiloJson.decodeReply(Tokens.serializer(), execute("POST", url("/api/v2/auth/refresh"), body, token = null), SERVER)
        } catch (e: SiloHttpException) {
            // Only a refused refresh token means the sign-in is gone. A busy or restarting server (429, 5xx) keeps
            // the token valid: report it as it is, so the next call can try again.
            if (e.code !in REFRESH_REFUSED) throw e
            throw SiloSignInEnded(e)
        }
        creds.accessToken = fresh.accessToken
        creds.refreshToken = fresh.refreshToken
        creds.onRotate(fresh)
    }

    private fun headers(token: String?): Headers = Headers.Builder().apply {
        add("Accept", "application/json")
        add("X-Silo-Client", CLIENT_NAME)
        add("X-Silo-Client-Version", host.appVersion)
        add("X-Silo-Device-Id", host.clientId)
        addUnsafeNonAscii("X-Silo-Device-Name", host.deviceName.take(120))
        add("X-Silo-Device-Platform", platform(host))
        add("X-Silo-Client-Family", if (host.isTelevision) "tv" else "mobile")
        if (token != null) add("Authorization", "Bearer $token")
        credentials?.profileId?.let { add("X-Profile-Id", it) }
        credentials?.profileToken?.let { add("X-Profile-Token", it) }
    }.build()

    private suspend fun execute(method: String, url: HttpUrl, json: String?, token: String?): String {
        val body: RequestBody? = when {
            json != null -> json.toRequestBody(JSON)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val request = Request.Builder().url(url).headers(headers(token)).method(method, body).build()
        return runInterruptible(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val problem = runCatching { SiloProblem.parse(response.peekBody(MAX_PROBLEM_BYTES).string()) }.getOrNull()
                    val wait = response.header("Retry-After")?.toLongOrNull()?.takeIf { it in 0..3_600 }?.times(1_000)
                    throw SiloHttpException(response.code, url.encodedPath, problem, wait)
                }
                response.body.string()
            }
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        /** Reads [url] on this thread, in a few seconds at most, with nothing of a sign-in; throws when it can't. */
        fun quickRead(client: OkHttpClient, url: HttpUrl): String {
            val quick = client.newBuilder().callTimeout(java.time.Duration.ofSeconds(5)).build()
            return quick.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.string()
            }
        }
        private const val MAX_PROBLEM_BYTES = 64L * 1024
        private const val SERVER = "The Silo server"

        /** Answers to a refresh that mean the refresh token itself was refused. */
        private val REFRESH_REFUSED = setOf(400, 401, 403)

        /** The app name Silo records for sign-ins, playback and its device list. */
        const val CLIENT_NAME = "Halko"

        /** Reads that take the artwork width parameters (Silo's ArtworkQuery). */
        private val ARTWORK_PATHS = listOf(
            Regex("/api/v2/catalog"),
            Regex("/api/v2/catalog/items/[^/]+(/episodes|/collections)?"),
            Regex("/api/v2/catalog/series/[^/]+/seasons(/[^/]+(/episodes)?)?"),
            Regex("/api/v2/home/sections(/[^/]+/items)?"),
            Regex("/api/v2/watchlist"),
            Regex("/api/v2/history"),
        )

        fun platform(host: HostContext) = if (host.isTelevision) "android-tv" else "android"
    }
}
