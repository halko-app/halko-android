// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.SyncService
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
internal data class TraktIds(val imdb: String? = null, val tmdb: Long? = null, val tvdb: Long? = null)

@Serializable
internal data class TraktMedia(val ids: TraktIds = TraktIds())

@Serializable
internal data class TraktEpisode(val season: Int = 0, val number: Int = 0)

@Serializable
internal data class TraktPlay(
    @SerialName("watched_at") val watchedAt: String? = null,
    val type: String = "",
    val movie: TraktMedia? = null,
    val show: TraktMedia? = null,
    val episode: TraktEpisode? = null,
)

@Serializable
internal data class TraktListed(val type: String = "", val movie: TraktMedia? = null, val show: TraktMedia? = null)

@Serializable
internal data class TraktSettings(val user: TraktUser = TraktUser())

@Serializable
internal data class TraktUser(val username: String? = null)

/** Trakt (api.trakt.tv) for a signed-in viewer. [token] supplies the current access token, refreshing as needed. */
class TraktSyncService(
    client: OkHttpClient,
    clientId: String,
    userAgent: String,
    private val token: suspend () -> String,
    apiUrl: HttpUrl = "https://api.trakt.tv".toHttpUrl(),
) : SyncService {

    override val kind = KIND

    private val http = TraktHttp(client, apiUrl, clientId, userAgent)

    override suspend fun accountName(): String =
        TraktJson.decodeFromString(TraktSettings.serializer(), call("GET", "users/settings").body).user.username ?: "Trakt"

    override suspend fun pullWatched(sinceEpochMs: Long?): List<SyncEntry> {
        val params = sinceEpochMs?.let { mapOf("start_at" to Instant.ofEpochMilli(it).toString()) }.orEmpty()
        return pages("users/me/history", params, ListSerializer(TraktPlay.serializer())).mapNotNull(::entry)
    }

    /** Trakt records every post as another play, so plays it already has (such as scrobbled ones) are left out. */
    override suspend fun pushWatched(entries: List<SyncEntry>) {
        val usable = entries.filter { it.identity.isUsable }
        if (usable.isEmpty()) return
        val there = pullWatched(usable.minOf { it.watchedAtEpochMs } - SAME_PLAY_MS)
        val fresh = usable.filter { e ->
            there.none { abs(it.watchedAtEpochMs - e.watchedAtEpochMs) < SAME_PLAY_MS && it.identity.matches(e.identity) }
        }
        fresh.chunked(MAX_PER_WRITE).forEach { call("POST", "sync/history", body = historyBody(it)) }
    }

    override suspend fun pullWatchlist(): List<SyncIdentity> =
        listOf("movies", "shows").flatMap { kind ->
            pages("sync/watchlist/$kind/added/desc", emptyMap(), ListSerializer(TraktListed.serializer()))
        }.mapNotNull { item ->
            val identity = item.movie?.let { SyncIdentity(MediaType.MOVIE, it.ids.external()) }
                ?: item.show?.let { SyncIdentity(MediaType.SHOW, it.ids.external()) }
            identity?.takeIf { it.isUsable }
        }

    override suspend fun addToWatchlist(identity: SyncIdentity) = changeWatchlist(identity, "sync/watchlist")

    override suspend fun removeFromWatchlist(identity: SyncIdentity) = changeWatchlist(identity, "sync/watchlist/remove")

    private suspend fun changeWatchlist(identity: SyncIdentity, path: String) {
        if (identity.ids.isEmpty) return
        val key = if (identity.type == MediaType.MOVIE) "movies" else "shows"
        val body = buildJsonObject { put(key, buildJsonArray { add(buildJsonObject { put("ids", identity.ids.json()) }) }) }
        call("POST", path, body = body.toString())
    }

    override suspend fun scrobble(event: ScrobbleEvent) {
        val body = scrobbleBody(event) ?: return
        val path = when (event.action) {
            ScrobbleEvent.Action.START -> "scrobble/start"
            ScrobbleEvent.Action.PAUSE -> "scrobble/pause"
            ScrobbleEvent.Action.STOP -> "scrobble/stop"
        }
        try {
            call("POST", path, body = body)
        } catch (e: TraktHttpException) {
            // Already scrobbled a moment ago, or stopped before one percent: nothing to record.
            if (e.code != 409 && e.code != 422) throw e
        }
    }

    private suspend fun <T> pages(path: String, params: Map<String, String>, list: kotlinx.serialization.KSerializer<List<T>>): List<T> {
        val out = ArrayList<T>()
        var page = 1
        while (page <= MAX_PAGES) {
            val response = call("GET", path, params + mapOf("page" to page.toString(), "limit" to PAGE_LIMIT.toString()))
            val items = TraktJson.decodeFromString(list, response.body)
            out += items
            val last = response.pageCount
            // Without a page count, a short page is the last.
            if (items.isEmpty() || (last != null && page >= last) || (last == null && items.size < PAGE_LIMIT)) break
            page++
        }
        return out
    }

    private suspend fun call(method: String, path: String, params: Map<String, String> = emptyMap(), body: String? = null): TraktResponse =
        try {
            http.request(method, path, params, body, token())
        } catch (e: TraktHttpException) {
            if (e.code == 401) throw SignInExpiredException("Sign in to Trakt again.")
            throw e
        }

    companion object {
        const val KIND = "trakt"
        private const val PAGE_LIMIT = 250
        /** 50,000 records, as for MDBList: a whole history read for the first time fits. */
        private const val MAX_PAGES = 200
        private const val MAX_PER_WRITE = 500
        /** Two records of one title this close together are one play. */
        private const val SAME_PLAY_MS = 12 * 60 * 60_000L

        internal fun TraktIds.external() =
            ExternalIds(imdb = imdb?.takeIf { it.isNotBlank() }, tmdb = tmdb?.takeIf { it > 0 }, tvdb = tvdb?.takeIf { it > 0 })

        private fun ExternalIds.json(): JsonObject = buildJsonObject {
            imdb?.let { put("imdb", it) }
            tmdb?.let { put("tmdb", it) }
            tvdb?.let { put("tvdb", it) }
        }

        internal fun entry(play: TraktPlay): SyncEntry? {
            val at = play.watchedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
            val identity = when (play.type) {
                "movie" -> play.movie?.let { SyncIdentity(MediaType.MOVIE, it.ids.external()) }
                "episode" -> {
                    val show = play.show ?: return null
                    val episode = play.episode?.takeIf { it.number > 0 } ?: return null
                    SyncIdentity(MediaType.EPISODE, show.ids.external(), episode.season, episode.number)
                }
                else -> null
            }
            return identity?.takeIf { it.isUsable }?.let { SyncEntry(it, at) }
        }

        /** { movies: [{ids, watched_at}], shows: [{ids, seasons: [{number, episodes: [{number, watched_at}]}]}] } */
        internal fun historyBody(entries: List<SyncEntry>): String = buildJsonObject {
            val movies = entries.filter { it.identity.type == MediaType.MOVIE }
            val shows = entries.filter { it.identity.type == MediaType.EPISODE }.groupBy { it.identity.ids }
            if (movies.isNotEmpty()) put("movies", buildJsonArray {
                movies.forEach { add(buildJsonObject { put("ids", it.identity.ids.json()); watchedAt(it) }) }
            })
            if (shows.isNotEmpty()) put("shows", buildJsonArray {
                shows.forEach { (ids, episodes) ->
                    add(buildJsonObject {
                        put("ids", ids.json())
                        put("seasons", buildJsonArray {
                            episodes.groupBy { it.identity.season ?: 0 }.toSortedMap().forEach { (season, inSeason) ->
                                add(buildJsonObject {
                                    put("number", season)
                                    put("episodes", buildJsonArray {
                                        inSeason.forEach { add(buildJsonObject { put("number", it.identity.episode ?: 0); watchedAt(it) }) }
                                    })
                                })
                            }
                        })
                    })
                }
            })
        }.toString()

        private fun JsonObjectBuilder.watchedAt(entry: SyncEntry) {
            put("watched_at", Instant.ofEpochMilli(entry.watchedAtEpochMs).toString())
        }

        internal fun scrobbleBody(event: ScrobbleEvent): String? {
            val identity = event.identity
            if (!identity.isUsable) return null
            return buildJsonObject {
                put("progress", (event.progressPercent.coerceIn(0f, 100f) * 100).roundToInt() / 100.0)
                when (identity.type) {
                    MediaType.MOVIE -> putJsonObject("movie") { put("ids", identity.ids.json()) }
                    MediaType.EPISODE -> {
                        putJsonObject("show") { put("ids", identity.ids.json()) }
                        putJsonObject("episode") {
                            put("season", identity.season)
                            put("number", identity.episode)
                        }
                    }
                    else -> return null
                }
            }.toString()
        }
    }
}
