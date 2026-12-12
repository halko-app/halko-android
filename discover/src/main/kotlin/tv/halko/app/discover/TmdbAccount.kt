// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.DeviceSignIn
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SignInPoll
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.SyncService
import tv.halko.app.provider.WatchlistUnsupported

/**
 * Signs a viewer in to their TMDB account with the TMDB key they already use. TMDB has no code to type: the viewer
 * approves at [ServiceCode.verificationUrl], so [ServiceCode.userCode] is empty. A session never expires by itself.
 */
class TmdbSignIn(client: OkHttpClient, credential: String, base: HttpUrl = TMDB) : DeviceSignIn {
    private val http = TmdbHttp(client, credential, base)

    override suspend fun requestCode(): ServiceCode {
        val token = http.call("GET", "authentication/token/new", RequestToken.serializer()).token
            ?: throw ProviderException("TMDB didn't start the sign-in. Try again.")
        // It becomes part of an address the viewer opens.
        if (!TOKEN.matches(token)) throw ProviderException("TMDB didn't start the sign-in. Try again.")
        return ServiceCode(token, "", "https://www.themoviedb.org/authenticate/$token", EXPIRES_S, INTERVAL_S)
    }

    override suspend fun poll(code: ServiceCode): SignInPoll = try {
        val session = http.call("POST", "authentication/session/new", Session.serializer(), buildJsonObject { put("request_token", code.deviceCode) }).id
        if (session == null) SignInPoll.Pending else SignInPoll.Approved(ServiceTokens(session, null, null))
    } catch (e: TmdbRefused) {
        when {
            e.status == NOT_APPROVED -> SignInPoll.Pending
            e.http == 429 -> SignInPoll.SlowDown
            e.http >= 500 -> SignInPoll.Pending
            else -> SignInPoll.Ended(if (e.status == BAD_KEY) e.message!! else "The sign-in wasn't approved. Start again.")
        }
    }

    /** A TMDB session doesn't expire; asked to refresh, it was turned down, so the viewer signs in again. */
    override suspend fun refresh(tokens: ServiceTokens): ServiceTokens = throw SignInExpiredException("Sign in to TMDB again.")

    override suspend fun signOut(tokens: ServiceTokens) {
        http.call("DELETE", "authentication/session", JsonObject.serializer(), buildJsonObject { put("session_id", tokens.access) })
    }

    private companion object {
        const val EXPIRES_S = 3600
        const val INTERVAL_S = 3
        const val NOT_APPROVED = 17
        const val BAD_KEY = 7
        val TOKEN = Regex("[A-Za-z0-9]{20,100}")
    }
}

/** A signed-in TMDB account: its watchlist. TMDB keeps no watched history, so none is read or sent. */
class TmdbAccountService(
    client: OkHttpClient,
    credential: String,
    base: HttpUrl = TMDB,
    private val session: suspend () -> String,
) : SyncService {
    private val http = TmdbHttp(client, credential, base)

    // An account's number never changes, so it is asked for once a session.
    private val accounts = ConcurrentHashMap<String, Account>()

    override val kind = KIND

    override suspend fun accountName(): String = account(session()).username?.takeIf { it.isNotBlank() } ?: "TMDB"

    override suspend fun pullWatched(sinceEpochMs: Long?): List<SyncEntry> = emptyList()

    override suspend fun pushWatched(entries: List<SyncEntry>) = Unit

    /**
     * Films and shows take turns: each list is newest first, and TMDB doesn't say when a title was added. All of it, or
     * a failure: a title missing from here is taken as removed on TMDB, so part of a list would remove the rest.
     */
    override suspend fun pullWatchlist(): List<SyncIdentity> {
        val films = watchlist("movies", MediaType.MOVIE)
        val shows = watchlist("tv", MediaType.SHOW)
        return (0 until maxOf(films.size, shows.size)).flatMap { listOfNotNull(films.getOrNull(it), shows.getOrNull(it)) }
    }

    override suspend fun addToWatchlist(identity: SyncIdentity) = setInWatchlist(identity, true)

    override suspend fun removeFromWatchlist(identity: SyncIdentity) = setInWatchlist(identity, false)

    private suspend fun watchlist(path: String, type: MediaType): List<SyncIdentity> {
        val out = LinkedHashSet<SyncIdentity>()
        var page = 1
        do {
            val got = signedIn { s ->
                http.call(
                    "GET", "account/${account(s).id}/watchlist/$path", Page.serializer(),
                    params = mapOf("session_id" to s, "sort_by" to "created_at.desc", "page" to page.toString()),
                )
            }
            val more = page < got.totalPages
            if (got.page != page || (page > 1 && got.results.isEmpty()) || (more && (got.results.isEmpty() || page == MOST_PAGES))) {
                throw ProviderException("TMDB didn't send the whole watchlist.")
            }
            out += got.results.map { SyncIdentity(type, ExternalIds(tmdb = it.id)) }
            page++
        } while (more)
        return out.toList()
    }

    private suspend fun setInWatchlist(identity: SyncIdentity, add: Boolean) {
        val type = when (identity.type) {
            MediaType.MOVIE -> "movie"
            MediaType.SHOW -> "tv"
            else -> throw WatchlistUnsupported("TMDB's watchlist holds only films and shows.")
        }
        // Never quietly: a title that seems to have been added, and isn't there, is taken as removed on TMDB.
        val id = identity.ids.tmdb ?: throw WatchlistUnsupported("TMDB doesn't know this title.")
        signedIn { s ->
            http.call(
                "POST", "account/${account(s).id}/watchlist", JsonObject.serializer(),
                buildJsonObject { put("media_type", type); put("media_id", id); put("watchlist", add) },
                mapOf("session_id" to s),
            )
        }
    }

    private suspend fun account(session: String): Account = accounts[session]
        ?: signedIn { http.call("GET", "account", Account.serializer(), params = mapOf("session_id" to session)) }.also { accounts[session] = it }

    /** TMDB turning the session down means the viewer ended it there; a refused key is the key's own problem. */
    private suspend fun <T> signedIn(block: suspend (String) -> T): T = try {
        block(session())
    } catch (e: TmdbRefused) {
        if (e.http == 401 && e.status != 7) throw SignInExpiredException("Sign in to TMDB again.") else throw e
    }

    companion object {
        const val KIND = "tmdb"
        private const val MOST_PAGES = 250
    }
}

/** A refusal from TMDB: the HTTP status, and TMDB's own code for why. */
private class TmdbRefused(val http: Int, val status: Int?, message: String) : ProviderException(message)

/** TMDB requests that act for an account. The key and the session are in the address, so no error ever names it. */
private class TmdbHttp(private val client: OkHttpClient, private val credential: String, private val base: HttpUrl) {
    /** v4 read tokens are JWTs; v3 keys are 32 hex characters. */
    private val isBearer = credential.count { it == '.' } == 2

    suspend fun <T> call(
        method: String,
        path: String,
        reply: kotlinx.serialization.KSerializer<T>,
        body: JsonObject? = null,
        params: Map<String, String> = emptyMap(),
    ): T {
        val url = base.newBuilder().addPathSegments(path).apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!isBearer) addQueryParameter("api_key", credential)
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").apply {
            if (isBearer) header("Authorization", "Bearer $credential")
            method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
        }.build()
        val (code, text) = runInterruptible(Dispatchers.IO) { client.newCall(request).execute().use { it.code to it.body.string() } }
        if (code !in 200..299) {
            val status = runCatching { TmdbJson.decodeFromString(Refusal.serializer(), text).code }.getOrNull()
            throw TmdbRefused(code, status, if (status == 7) "TMDB didn't accept your key." else "TMDB returned an error (HTTP $code).")
        }
        return try {
            TmdbJson.decodeFromString(reply, text)
        } catch (e: kotlinx.serialization.SerializationException) {
            throw ProviderException("TMDB sent something Halko couldn't read.") // the cause would quote it
        }
    }
}

private val TMDB = "https://api.themoviedb.org/3".toHttpUrl()

@Serializable
private class Refusal(@SerialName("status_code") val code: Int? = null)

@Serializable
private class RequestToken(@SerialName("request_token") val token: String? = null)

@Serializable
private class Session(@SerialName("session_id") val id: String? = null)

@Serializable
private class Account(val id: Long, val username: String? = null)

@Serializable
private class Page(val page: Int, val results: List<Entry>, @SerialName("total_pages") val totalPages: Int)

@Serializable
private class Entry(val id: Long)
