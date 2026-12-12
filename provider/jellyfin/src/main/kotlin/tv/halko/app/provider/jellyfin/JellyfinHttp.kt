// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.RequestPaths
import tv.halko.app.provider.ServerAddress
import tv.halko.app.provider.SignInExpiredException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Which server: the API is shared, but the sign-in header and some user paths differ. */
enum class JfFlavour(val label: String) {
    JELLYFIN("Jellyfin"),
    EMBY("Emby"),
}

class JfHttpException(val code: Int, path: String) : IOException("Server returned HTTP $code for $path")

/**
 * HTTP for one Jellyfin or Emby server. [base] is the server's address (with Emby's `/emby` added); [token] and
 * [userId] are set once signed in.
 */
internal class JellyfinHttp(
    client: OkHttpClient,
    private val host: HostContext,
    val flavour: JfFlavour,
    val base: HttpUrl,
    val token: String? = null,
    val userId: String? = null,
    /** One per signed-in user: Jellyfin signs a device's other sessions out when the same DeviceId signs in. */
    val deviceId: String = host.clientId,
    /** The server's name as Halko shows it, for messages. */
    private val name: String = flavour.label,
) {
    /**
     * The client, with Emby's sign-in headers kept to this server: OkHttp drops `Authorization` when a redirect leads
     * to another host, but not Emby's own headers.
     */
    private val client: OkHttpClient = client.newBuilder().addNetworkInterceptor { chain ->
        val request = chain.request()
        if (isServer(request.url)) {
            chain.proceed(request)
        } else {
            chain.proceed(request.newBuilder().removeHeader("X-Emby-Authorization").removeHeader("X-Emby-Token").build())
        }
    }.build()

    /** Whether [url] is this server's own address (its scheme, host and port), so it may carry the sign-in. */
    fun isServer(url: HttpUrl): Boolean =
        url.scheme == base.scheme && url.host.equals(base.host, ignoreCase = true) && url.port == base.port

    /** `MediaBrowser Client="Halko", Device="…", DeviceId="…", Version="…", Token="…"`. */
    fun authorization(): String = buildString {
        append("MediaBrowser ")
        append("Client=\"Halko\", ")
        append("Device=\"${quote(host.deviceName)}\", ")
        append("DeviceId=\"${quote(deviceId)}\", ")
        append("Version=\"${quote(host.appVersion)}\"")
        if (token != null) append(", Token=\"$token\"")
    }

    /**
     * Jellyfin reads `Authorization`; Emby reads `X-Emby-Authorization` and `X-Emby-Token`. Players and subtitle
     * downloads get the same headers.
     */
    fun headers(): Map<String, String> = buildMap {
        when (flavour) {
            JfFlavour.JELLYFIN -> put("Authorization", authorization())
            JfFlavour.EMBY -> {
                put("X-Emby-Authorization", authorization())
                token?.let { put("X-Emby-Token", it) }
            }
        }
        put("Accept", "application/json")
    }

    fun url(path: String, params: Map<String, Any?> = emptyMap()): HttpUrl = base.newBuilder().apply {
        RequestPaths.checked(path).trim('/').split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
        params.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) }
    }.build()

    /** Resolves a server-relative URL (a transcoding or subtitle URL) against the server's address. */
    fun resolve(relative: String): HttpUrl {
        if ("://" in relative) return relative.toHttpUrlOrNull() ?: throw ProviderException("The server sent a stream address Halko can't read.")
        // Relative to the server's own base path (a reverse proxy's /jellyfin), without Emby's /emby.
        val basePath = base.encodedPath.trimEnd('/').removeSuffix("/emby")
        val path = basePath + "/" + relative.trimStart('/')
        return base.newBuilder().encodedPath("/").query(null).build().resolve(path)
            ?: throw ProviderException("The server sent a stream address Halko can't read.")
    }

    suspend fun get(path: String, params: Map<String, Any?> = emptyMap()): String = execute(request(url(path, params)).get().build())

    suspend fun post(path: String, params: Map<String, Any?> = emptyMap(), json: String? = null): String =
        execute(request(url(path, params)).post((json ?: "").toRequestBody(JSON)).build())

    suspend fun delete(path: String, params: Map<String, Any?> = emptyMap()): String = execute(request(url(path, params)).delete().build())

    private fun request(url: HttpUrl) = Request.Builder().url(url).apply {
        headers().forEach { (k, v) -> addHeaderLenient(k, v) }
    }

    private fun Request.Builder.addHeaderLenient(name: String, value: String) = apply {
        // Device names are chosen by people and may hold characters a header can't.
        header(name, value.filter { it.code in 0x20..0x7e })
    }

    private suspend fun execute(request: Request): String = call(client.newCall(request)) { response ->
        // With a saved token, a 401 means the server no longer accepts it (it was signed out or deleted there).
        // Without one it is a refused password, which the sign-in reports itself.
        if (response.code == 401 && token != null) {
            throw SignInExpiredException(
                "Your ${flavour.label} sign-in for \"$name\" has expired. Remove the server and add it again to sign in.",
            )
        }
        if (!response.isSuccessful) throw JfHttpException(response.code, request.url.encodedPath)
        response.body.string()
    }

    /**
     * Runs [call] on the IO threads. Leaving (a timeout, a closed screen) cancels the call itself: a socket blocked
     * reading doesn't wake for an interrupted thread, so without this a silent server holds the caller for the
     * client's whole read timeout.
     */
    private suspend fun <T> call(call: Call, read: (Response) -> T): T = coroutineScope {
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            runInterruptible(Dispatchers.IO) { call.execute().use(read) }
        } catch (e: IOException) {
            // The closed socket's error, once cancelled, is the cancellation.
            ensureActive()
            throw e
        } finally {
            watcher.cancel()
        }
    }

    /**
     * Downloads [bytes] from the server's speed endpoint (`Playback/BitrateTest`) and returns how long it took in
     * milliseconds; null when it failed or took more than [SPEED_TIMEOUT_MS].
     */
    suspend fun timedDownload(bytes: Int): Long? = runInterruptible(Dispatchers.IO) {
        val call = client.newBuilder().callTimeout(java.time.Duration.ofMillis(SPEED_TIMEOUT_MS)).build()
            .newCall(request(url("Playback/BitrateTest", mapOf("Size" to bytes))).get().build())
        val started = System.nanoTime()
        runCatching {
            call.execute().use { response ->
                if (!response.isSuccessful) return@use null
                val source = response.body.source()
                val buffer = okio.Buffer()
                var got = 0L
                while (true) {
                    val n = source.read(buffer, 64 * 1024)
                    if (n == -1L) break
                    got += n
                    buffer.clear()
                }
                // Fewer bytes than asked (an empty answer) measures nothing: it would read as a very fast connection.
                if (got < bytes) return@use null
                (System.nanoTime() - started) / 1_000_000
            }
        }.getOrNull()
    }

    /** Opens the server's live connection at [url] (see [JfLibraryChanges]), with the usual sign-in headers. */
    fun webSocket(url: HttpUrl, listener: okhttp3.WebSocketListener): okhttp3.WebSocket =
        client.newWebSocket(request(url).build(), listener)

    fun signedIn(token: String, userId: String) = JellyfinHttp(client, host, flavour, base, token, userId, deviceId, name)

    private fun quote(s: String) = s.replace("\"", "'")

    companion object {
        /** A speed download that takes longer than this has said enough: the connection is slow. */
        private const val SPEED_TIMEOUT_MS = 5_000L

        private val JSON = "application/json".toMediaType()

        /** Reads [url] on this thread, in a few seconds at most, with nothing of a sign-in; throws when it can't. */
        fun quickRead(client: OkHttpClient, url: HttpUrl): String {
            val quick = client.newBuilder().callTimeout(java.time.Duration.ofSeconds(5)).build()
            return quick.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.string()
            }
        }

        /**
         * "192.168.1.20:8096", "jellyfin.example.com" or a full URL. Plain HTTP is assumed for bare addresses on a
         * local network; the default port is 8096. Emby's API lives under `/emby`.
         */
        fun parseServerUrl(input: String, flavour: JfFlavour): HttpUrl {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isEmpty()) throw ProviderException("Enter the server's address.")
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            val parsed = withScheme.toHttpUrlOrNull() ?: throw ProviderException("That doesn't look like a server address.")
            val withPort = if (!trimmed.contains("://") && !Regex(":\\d+").containsMatchIn(trimmed.substringBefore('/'))) {
                parsed.newBuilder().port(8096).build()
            } else {
                parsed
            }
            val path = withPort.encodedPath.trimEnd('/')
            // A pasted browser address can carry a query or a "#/home" part; neither belongs in a server address.
            val clean = withPort.newBuilder().query(null).fragment(null)
            return when {
                flavour == JfFlavour.EMBY && !path.endsWith("/emby") -> clean.encodedPath("$path/emby").build()
                else -> clean.encodedPath(path.ifEmpty { "/" }).build()
            }
        }

        /**
         * The addresses to try for what was pasted, best first: the pasted path, then each shorter one down to the
         * host (see [ServerAddress]). A server behind a folder keeps it, because the longest path is tried first.
         */
        fun serverUrlCandidates(input: String, flavour: JfFlavour): List<HttpUrl> {
            val first = parseServerUrl(input, flavour)
            val basePath = first.encodedPath.trimEnd('/').removeSuffix("/emby")
            return ServerAddress.pathsToTry(basePath).map { p ->
                val path = if (flavour == JfFlavour.EMBY) p.trimEnd('/') + "/emby" else p
                first.newBuilder().encodedPath(path).build()
            }
        }
    }
}

/**
 * Paths that differ between the servers. Jellyfin 10.9+ takes the user as a parameter and has dropped some of the
 * `/Users/{id}/…` forms; Emby still uses them.
 */
internal class JfRoutes(private val flavour: JfFlavour, private val userId: String) {
    private val jellyfin = flavour == JfFlavour.JELLYFIN

    /** (path, extra parameters) */
    fun views() = if (jellyfin) "UserViews" to mapOf("userId" to userId) else "Users/$userId/Views" to emptyMap()
    fun items() = if (jellyfin) "Items" to mapOf("userId" to userId) else "Users/$userId/Items" to emptyMap()
    fun item(id: String) = if (jellyfin) "Items/$id" to mapOf("userId" to userId) else "Users/$userId/Items/$id" to emptyMap()
    fun resume() = if (jellyfin) "UserItems/Resume" to mapOf("userId" to userId) else "Users/$userId/Items/Resume" to emptyMap()
    fun latest() = if (jellyfin) "Items/Latest" to mapOf("userId" to userId) else "Users/$userId/Items/Latest" to emptyMap()
    fun played(id: String) = if (jellyfin) "UserPlayedItems/$id" to mapOf("userId" to userId) else "Users/$userId/PlayedItems/$id" to emptyMap()
    fun specialFeatures(id: String) =
        if (jellyfin) "Items/$id/SpecialFeatures" to mapOf("userId" to userId) else "Users/$userId/Items/$id/SpecialFeatures" to emptyMap()
    fun localTrailers(id: String) =
        if (jellyfin) "Items/$id/LocalTrailers" to mapOf("userId" to userId) else "Users/$userId/Items/$id/LocalTrailers" to emptyMap()
    fun favourite(id: String) =
        if (jellyfin) "UserFavoriteItems/$id" to mapOf("userId" to userId) else "Users/$userId/FavoriteItems/$id" to emptyMap()
    fun recommendations() = "Movies/Recommendations" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
    fun nextUp() = "Shows/NextUp" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
    fun episodes(seriesId: String) = "Shows/$seriesId/Episodes" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
    fun similar(id: String) = "Items/$id/Similar" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
    fun themeSongs(id: String) = "Items/$id/ThemeSongs" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
    fun playbackInfo(id: String) = "Items/$id/PlaybackInfo" to mapOf((if (jellyfin) "userId" else "UserId") to userId)
}
