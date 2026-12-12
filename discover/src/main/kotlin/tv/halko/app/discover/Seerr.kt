// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ProviderException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

enum class RequestStatus(val label: String) {
    NONE("Not on your server"),
    REQUESTED("Requested"),
    DOWNLOADING("Requested · downloading"),
    PARTLY_AVAILABLE("Partly available"),
    AVAILABLE("Available"),
    /** The server won't take a request from this profile now: its request limit is used up. */
    LIMIT_REACHED("Request limit reached"),
    /** The server won't take a request for this title at all. */
    UNAVAILABLE("Can't be requested"),
    ;

    /** There is nothing to ask for: it's already asked for, or the server won't take a request. */
    val blocksRequest: Boolean get() = this == REQUESTED || this == DOWNLOADING || this == LIMIT_REACHED || this == UNAVAILABLE
}

/** A profile's own Seerr sign-in: the session cookie's value, and who it is. */
data class SeerrSession(val cookie: String, val userId: Long, val name: String)

/** How a Seerr lets people sign in, from its public settings. */
data class SeerrLogins(
    /** The media server Seerr uses: [PLEX], [JELLYFIN] or [EMBY]; anything else while Seerr isn't set up. */
    val mediaServer: Int = PLEX,
    /** Sign-in with the media server's own accounts. */
    val mediaServerLogin: Boolean = true,
    /** Sign-in with accounts made in Seerr itself (an email address and a password). */
    val localLogin: Boolean = false,
    /** The address Seerr's admin gave for its Jellyfin or Emby server, when they gave one. */
    val externalHost: String? = null,
) {
    companion object {
        const val PLEX = 1
        const val JELLYFIN = 2
        const val EMBY = 3
    }
}

/** Seerr no longer accepts the session (it ended or was signed out): sign in again. */
class SeerrSignedOut : ProviderException("Your Seerr sign-in has ended.")

/** Seerr has no such thing (a request that was deleted). */
class SeerrNotFound : ProviderException("Seerr returned an error (HTTP 404).")

/** One of the profile's own Seerr requests, as far as telling its changes needs. */
data class SeerrRequest(
    val id: Long,
    val type: MediaType,
    val tmdbId: Long,
    /** The request's status: 1 pending, 2 approved, 3 declined, 4 failed, 5 completed. */
    val status: Int,
    /** Its title's status in the quality asked for (4K or not): 1 unknown, 2 pending, 3 processing, 4 partly available, 5 available, 6 blocklisted, 7 deleted. */
    val mediaStatus: Int?,
    /** For a show, each requested season's status, in the request's codes: 5 once that season is in. */
    val seasons: List<Int> = emptyList(),
    /** Who asked; null when Seerr leaves it out. */
    val requestedBy: Long? = null,
)

/** A title's name and poster as Seerr gives them. */
data class SeerrTitle(val name: String, val poster: String?)

/**
 * Requests through Overseerr / Jellyseerr ("Seerr"), which forward to Radarr and Sonarr. Each Halko profile signs in as
 * its own Seerr user, so its requests carry its name and follow its permissions and limits.
 */
class SeerrClient(client: OkHttpClient, serverUrl: String, private val session: SeerrSession? = null) {

    // Never follows a redirect: the session cookie, and on a 307 or 308 the sign-in itself, would go on to wherever it names.
    private val client: OkHttpClient = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private val base: HttpUrl = normalize(serverUrl) ?: throw ProviderException("Enter the Seerr address, e.g. http://192.168.1.20:5055.")

    /** How this Seerr lets people sign in. Needs no sign-in, so it also checks the address. */
    suspend fun logins(): SeerrLogins {
        val body = call("GET", "api/v1/settings/public", null).body
        return parseLogins(body) ?: throw ProviderException("That address doesn't look like Overseerr or Jellyseerr.")
    }

    /** Signs in the Plex account that owns [token]. */
    suspend fun signInWithPlex(token: String): SeerrSession =
        signIn("api/v1/auth/plex", buildJsonObject { put("authToken", token) }.toString(), PLEX_REFUSED)

    /** Signs in with a Jellyfin or Emby user name and password; Seerr checks them with the server itself. */
    suspend fun signInWithMediaServer(username: String, password: String): SeerrSession =
        signIn("api/v1/auth/jellyfin", buildJsonObject { put("username", username); put("password", password) }.toString(), PASSWORD_REFUSED)

    /** Signs in with an account made in Seerr itself. */
    suspend fun signInWithEmail(email: String, password: String): SeerrSession =
        signIn("api/v1/auth/local", buildJsonObject { put("email", email); put("password", password) }.toString(), PASSWORD_REFUSED)

    /** Ends the session on Seerr. */
    suspend fun signOut() {
        call("POST", "api/v1/auth/logout", "{}")
    }

    private suspend fun signIn(path: String, json: String, refused: String): SeerrSession {
        val reply = try {
            call("POST", path, json, signingIn = true)
        } catch (e: SeerrSignedOut) {
            throw ProviderException(refused, e)
        }
        val cookie = sessionCookie(reply.cookies) ?: throw ProviderException("Seerr didn't start a session. Try again.")
        val (id, name) = parseUser(reply.body) ?: throw ProviderException("Seerr's answer wasn't understood. Try again.")
        return SeerrSession(cookie, id, name)
    }

    /** Requests a movie, or every season of a show. */
    suspend fun request(type: MediaType, tmdbId: Long) {
        val body = buildJsonObject {
            put("mediaType", if (type == MediaType.MOVIE) "movie" else "tv")
            put("mediaId", tmdbId)
            if (type != MediaType.MOVIE) put("seasons", "all")
        }.toString()
        // A 202 is Seerr saying it made no request: every season is already requested or on a server.
        val reply = call("POST", "api/v1/request", body)
        if (reply.code == 202) throw ProviderException(NOTHING_LEFT)
        val made = json(reply.body)
        if ((made?.number("id") ?: 0L) <= 0L || made?.get("success") == JsonPrimitive(false)) {
            val message = (made?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content
            throw ProviderException(message?.takeIf { it.isNotBlank() } ?: "Seerr didn't confirm the request.")
        }
    }

    /** Where a title stands in Seerr: not requested, requested, downloading, or (partly) on the server. */
    suspend fun status(type: MediaType, tmdbId: Long): RequestStatus {
        val body = call("GET", "api/v1/${if (type == MediaType.MOVIE) "movie" else "tv"}/$tmdbId", null).body
        return parseStatus(body)
    }

    /**
     * The signed-in user's newest [take] requests, the most recently changed first. Seerr gives someone who isn't an admin
     * only their own; an older one ignores `requestedBy` and gives an admin everyone's, so only theirs are kept.
     */
    suspend fun myRequests(take: Int): List<SeerrRequest> {
        val me = session?.userId ?: throw SeerrSignedOut()
        val query = mapOf("take" to "$take", "skip" to "0", "sort" to "modified", "filter" to "all", "requestedBy" to "$me")
        return parseRequests(call("GET", "api/v1/request", null, query = query).body).filter { it.requestedBy == null || it.requestedBy == me }
    }

    /** One request; null when it has been deleted. */
    suspend fun requestById(id: Long): SeerrRequest? = try {
        parseRequest(json(call("GET", "api/v1/request/$id", null).body))
            ?: throw ProviderException("Seerr's answer wasn't understood. Try again.")
    } catch (e: SeerrNotFound) {
        null
    }

    /** A title's name and poster; null when Seerr's answer has no name. */
    suspend fun title(type: MediaType, tmdbId: Long): SeerrTitle? =
        parseTitle(call("GET", "api/v1/${if (type == MediaType.MOVIE) "movie" else "tv"}/$tmdbId", null).body)

    private class Reply(val body: String, val cookies: List<String>, val code: Int = 200)

    /** The cookie and header a Seerr with CSRF protection on wants with each change; null until one asks. */
    @Volatile private var csrf: Pair<String, String>? = null

    private suspend fun call(method: String, path: String, json: String?, signingIn: Boolean = false, query: Map<String, String> = emptyMap()): Reply {
        try {
            return send(method, path, json, signingIn, query)
        } catch (e: Refused) {
            // With CSRF protection on, Seerr refuses a change that lacks its token: fetch one and try once more.
            if (method != "GET" && csrf == null) {
                val tokens = try {
                    csrfTokens(send("GET", "api/v1/settings/public", null, signingIn = false).cookies)
                } catch (retry: Refused) {
                    null
                } catch (retry: ProviderException) {
                    null
                }
                if (tokens != null) {
                    csrf = tokens
                    try {
                        return send(method, path, json, signingIn, query)
                    } catch (again: Refused) {
                        throw refusal(again, signingIn)
                    }
                }
            }
            throw refusal(e, signingIn)
        }
    }

    /** Seerr answers 403 both when the account may not do something and when its session has ended: ask which. */
    private suspend fun refusal(e: Refused, signingIn: Boolean): ProviderException {
        if (signingIn || session == null) return e.reason
        val signedIn = try {
            send("GET", "api/v1/auth/me", null, signingIn = false)
            true
        } catch (gone: SeerrSignedOut) {
            false
        } catch (gone: Refused) {
            false
        }
        return if (signedIn) e.reason else SeerrSignedOut()
    }

    /** A 403, held back until a retry with a CSRF token has been tried. */
    private class Refused(val reason: ProviderException) : Exception()

    private suspend fun send(method: String, path: String, json: String?, signingIn: Boolean, query: Map<String, String> = emptyMap()): Reply {
        val cookies = listOfNotNull(session?.let { "$COOKIE=${it.cookie}" }, csrf?.let { "$CSRF_COOKIE=${it.first}" })
        val request = Request.Builder()
            .url(base.newBuilder().addPathSegments(path).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build())
            .header("Accept", "application/json")
            .apply { if (cookies.isNotEmpty()) header("Cookie", cookies.joinToString("; ")) }
            .apply { csrf?.let { header("X-XSRF-TOKEN", it.second) } }
            .method(method, json?.toRequestBody("application/json".toMediaType()))
            .build()
        return runInterruptible(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> Reply(response.body.string(), response.headers("Set-Cookie"), response.code)
                        response.code == 401 -> throw SeerrSignedOut()
                        response.code == 403 && signingIn -> throw Refused(SeerrSignedOut())
                        response.code == 403 -> throw Refused(ProviderException("Your Seerr account isn't allowed to do that."))
                        response.code == 404 && !signingIn -> throw SeerrNotFound()
                        response.code == 409 -> throw ProviderException("This has already been requested.")
                        signingIn && response.code == 500 -> throw ProviderException("That way of signing in is turned off in Seerr.")
                        response.code in 300..399 -> throw ProviderException(redirected(base, request.url, response.header("Location")))
                        else -> throw ProviderException("Seerr returned an error (HTTP ${response.code}).")
                    }
                }
            } catch (e: ProviderException) {
                throw e
            } catch (e: Refused) {
                throw e
            } catch (e: IOException) {
                throw ProviderException("Couldn't reach Seerr at $base.", e)
            }
        }
    }

    companion object {
        private const val PLEX_REFUSED = "Seerr didn't let this Plex account in. Ask whoever runs Seerr to add it."
        private const val PASSWORD_REFUSED = "Seerr didn't accept that user name and password."

        /** A request Seerr didn't make, because there was nothing left to ask for. */
        const val NOTHING_LEFT = "There's nothing left to request: every season is already requested or on a server."

        /** A redirect Halko didn't follow, to anywhere but the same machine over https. */
        const val MOVED = "Seerr sent Halko to another address. Check the Seerr address in Settings › Discover & requests."

        /**
         * What to say when Seerr answers [from] with a redirect to [location]. Only a move from http to https on the same
         * machine names the address to use instead ([saved] with the new scheme and port): any other target could be
         * someone else's, so it is never suggested, and the sign-in never follows it.
         */
        fun redirected(saved: HttpUrl, from: HttpUrl, location: String?): String {
            val to = location?.let { from.resolve(it) } ?: return MOVED
            if (from.scheme != "http" || to.scheme != "https" || to.host != from.host) return MOVED
            val use = saved.newBuilder().scheme("https").port(to.port).build()
            return "This Seerr answers at $use instead. Change its address in Settings › Discover & requests."
        }

        /** The name of Seerr's session cookie. */
        const val COOKIE = "connect.sid"

        private const val CSRF_COOKIE = "_csrf"

        /** The CSRF cookie and the token to send back as a header, when Seerr's CSRF protection is on; null when it's off. */
        fun csrfTokens(setCookies: List<String>): Pair<String, String>? {
            fun value(name: String) = setCookies.firstNotNullOfOrNull { header ->
                header.substringBefore(';').trim().takeIf { it.startsWith("$name=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }
            }
            val cookie = value(CSRF_COOKIE) ?: return null
            val token = value("XSRF-TOKEN") ?: return null
            return cookie to java.net.URLDecoder.decode(token, "UTF-8")
        }

        /** The session cookie's value from a reply's Set-Cookie headers. */
        fun sessionCookie(setCookies: List<String>): String? = setCookies.firstNotNullOfOrNull { header ->
            header.substringBefore(';').trim().takeIf { it.startsWith("$COOKIE=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }
        }

        /** The public settings' sign-in choices; null when [body] isn't Seerr's. Older versions leave out what they lack. */
        fun parseLogins(body: String): SeerrLogins? {
            val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull() as? kotlinx.serialization.json.JsonObject
                ?: return null
            if ("localLogin" !in o && "mediaServerType" !in o) return null
            fun flag(name: String) = (o[name] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
            val type = (o["mediaServerType"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
            return SeerrLogins(
                mediaServer = type ?: SeerrLogins.PLEX,
                mediaServerLogin = flag("mediaServerLogin") ?: true,
                localLogin = flag("localLogin") ?: false,
                externalHost = (o["jellyfinExternalHost"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        /** The signed-in user's id and the name Seerr shows for them. */
        fun parseUser(body: String): Pair<Long, String>? {
            val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull() as? kotlinx.serialization.json.JsonObject
                ?: return null
            fun text(name: String) = (o[name] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            val id = (o["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return null
            val name = text("displayName") ?: text("username") ?: text("plexUsername") ?: text("jellyfinUsername") ?: text("email") ?: "User $id"
            return id to name
        }

        /**
         * Seerr's mediaInfo.status: 1 unknown, 2 pending, 3 processing, 4 partly available, 5 available, 6 blocklisted,
         * 7 deleted. After a decline Seerr sets it back to unknown but keeps the request, so only a request still pending
         * (1) or approved (2) counts as one.
         */
        fun parseStatus(body: String): RequestStatus {
            val info = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull()
                ?.let { it as? kotlinx.serialization.json.JsonObject }
                ?.get("mediaInfo") as? kotlinx.serialization.json.JsonObject ?: return RequestStatus.NONE
            val code = (info["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
            val requests = (info["requests"] as? kotlinx.serialization.json.JsonArray).orEmpty().count { r ->
                val status = ((r as? kotlinx.serialization.json.JsonObject)?.get("status") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                status == null || status == 1 || status == 2
            }
            return when (code) {
                2 -> RequestStatus.REQUESTED
                3 -> RequestStatus.DOWNLOADING
                4 -> RequestStatus.PARTLY_AVAILABLE
                5 -> RequestStatus.AVAILABLE
                6 -> RequestStatus.UNAVAILABLE
                7 -> RequestStatus.NONE
                else -> if (requests > 0) RequestStatus.REQUESTED else RequestStatus.NONE
            }
        }

        private fun json(body: String): kotlinx.serialization.json.JsonObject? =
            runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull() as? kotlinx.serialization.json.JsonObject

        private fun kotlinx.serialization.json.JsonObject.number(name: String): Long? =
            (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()

        /** The requests in a page of Seerr's request list; one that can't be read is left out. */
        fun parseRequests(body: String): List<SeerrRequest> =
            (json(body)?.get("results") as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { parseRequest(it as? kotlinx.serialization.json.JsonObject) }

        /** One request; null without an id, a status, or a title it is for. */
        fun parseRequest(o: kotlinx.serialization.json.JsonObject?): SeerrRequest? {
            o ?: return null
            val media = o["media"] as? kotlinx.serialization.json.JsonObject ?: return null
            val tmdbId = media.number("tmdbId")?.takeIf { it > 0 } ?: return null
            val kind = (o["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: (media["mediaType"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val type = when (kind) {
                "movie" -> MediaType.MOVIE
                "tv" -> MediaType.SHOW
                else -> return null
            }
            val is4k = (o["is4k"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
            return SeerrRequest(
                id = o.number("id") ?: return null,
                type = type,
                tmdbId = tmdbId,
                status = o.number("status")?.toInt() ?: return null,
                mediaStatus = media.number(if (is4k) "status4k" else "status")?.toInt(),
                seasons = (o["seasons"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                    .mapNotNull { (it as? kotlinx.serialization.json.JsonObject)?.number("status")?.toInt() },
                requestedBy = (o["requestedBy"] as? kotlinx.serialization.json.JsonObject)?.number("id"),
            )
        }

        /** A movie's or show's name and poster from Seerr's title page; null without a name. */
        fun parseTitle(body: String): SeerrTitle? {
            val o = json(body) ?: return null
            fun text(name: String) = (o[name] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            val name = text("title") ?: text("name") ?: return null
            return SeerrTitle(name, text("posterPath")?.let { "https://image.tmdb.org/t/p/w342$it" })
        }

        /** The address as a person would read it in the sign-in dialog: host, and the port when it isn't the scheme's own. */
        fun place(input: String): String? = normalize(input)?.let { u ->
            if (u.port == HttpUrl.defaultPort(u.scheme)) u.host else "${u.host}:${u.port}"
        }

        fun normalize(input: String): HttpUrl? {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val url = (if ("://" in trimmed) trimmed else "http://$trimmed").toHttpUrlOrNull() ?: return null
            return url.newBuilder().apply { if (!url.encodedPath.endsWith("/")) addPathSegment("") }.build()
        }
    }
}
