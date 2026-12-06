// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.SyncService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import kotlin.math.roundToInt

class MdbListHttpException(val code: Int, val retryAfterSeconds: Long?) : IOException("MDBList returned HTTP $code")

internal val MdbJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

@Serializable
internal data class MdbIds(
    val imdb: String? = null,
    val tmdb: Long? = null,
    val tvdb: Long? = null,
)

@Serializable
internal data class MdbUser(val username: String? = null, val name: String? = null)

@Serializable
internal data class MdbRef(val ids: MdbIds = MdbIds())

@Serializable
internal data class MdbEpisodeRef(val season: Int = 0, val number: Int = 0)

@Serializable
internal data class MdbWatchedMovie(
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
    @SerialName("watched_at") val watchedAt: String? = null,
    val movie: MdbRef = MdbRef(),
)

/** MDBList returns episode rows with season/number inline or nested under "episode". */
@Serializable
internal data class MdbWatchedEpisode(
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
    @SerialName("watched_at") val watchedAt: String? = null,
    val season: Int = 0,
    val number: Int = 0,
    val show: MdbRef = MdbRef(),
    val episode: MdbEpisodeRef? = null,
)

@Serializable
internal data class MdbPagination(@SerialName("next_cursor") val nextCursor: String? = null, @SerialName("has_more") val hasMore: Boolean = false)

@Serializable
internal data class MdbWatchedPage(
    val movies: List<MdbWatchedMovie> = emptyList(),
    val episodes: List<MdbWatchedEpisode> = emptyList(),
    val pagination: MdbPagination? = null,
)

@Serializable
internal data class MdbWatchlistItem(val ids: MdbIds = MdbIds(), val mediatype: String? = null)

@Serializable
internal data class MdbWatchlistPage(
    val movies: List<MdbWatchlistItem> = emptyList(),
    val shows: List<MdbWatchlistItem> = emptyList(),
    val pagination: MdbPagination? = null,
)

/**
 * MDBList (api.mdblist.com) with a personal API key, sent as the `apikey` query
 * parameter. Requests are paced to about one a second: the free tier allows 1,000
 * requests a day plus a short-window limit.
 */
class MdbListSyncService(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val baseUrl: HttpUrl = "https://api.mdblist.com".toHttpUrl(),
) : SyncService {

    override val kind = KIND

    private val http = MdbListHttp(client, apiKey, baseUrl)

    override suspend fun accountName(): String {
        val user = try {
            MdbJson.decodeFromString(MdbUser.serializer(), request("GET", "user"))
        } catch (e: MdbListHttpException) {
            if (e.code == 401 || e.code == 403) throw ProviderException("MDBList rejected the API key.", e)
            throw e
        }
        return user.username ?: user.name ?: "MDBList"
    }

    override suspend fun pullWatched(sinceEpochMs: Long?): List<SyncEntry> {
        val out = ArrayList<SyncEntry>()
        var cursor: String? = null
        var pages = 0
        do {
            val params = buildMap {
                put("limit", PAGE_LIMIT.toString())
                // MDBList refuses "since" together with a cursor; it applies to the whole set.
                if (cursor == null && sinceEpochMs != null) put("since", Instant.ofEpochMilli(sinceEpochMs).toString())
                cursor?.let { put("cursor", it) }
            }
            val page = MdbJson.decodeFromString(MdbWatchedPage.serializer(), request("GET", "sync/watched", params))
            page.movies.forEach { m ->
                val at = timestamp(m.lastWatchedAt ?: m.watchedAt) ?: return@forEach
                out += SyncEntry(SyncIdentity(MediaType.MOVIE, m.movie.ids.toExternal()), at)
            }
            page.episodes.forEach { e ->
                val at = timestamp(e.lastWatchedAt ?: e.watchedAt) ?: return@forEach
                val season = e.season.takeIf { it > 0 } ?: e.episode?.season ?: 0
                val number = e.number.takeIf { it > 0 } ?: e.episode?.number ?: 0
                if (number <= 0) return@forEach
                out += SyncEntry(SyncIdentity(MediaType.EPISODE, e.show.ids.toExternal(), season, number), at)
            }
            cursor = page.pagination?.takeIf { it.hasMore }?.nextCursor
            pages++
        } while (cursor != null && pages < MAX_PAGES)
        return out.filter { it.identity.isUsable }
    }

    override suspend fun pushWatched(entries: List<SyncEntry>) {
        val usable = entries.filter { it.identity.isUsable }
        val movies = usable.filter { it.identity.type == MediaType.MOVIE }
        val episodesByShow = usable.filter { it.identity.type == MediaType.EPISODE }.groupBy { it.identity.ids }

        movies.chunked(MAX_ITEMS_PER_WRITE).forEach { chunk ->
            request("POST", "sync/watched", body = watchedBody(chunk, emptyMap()))
        }
        episodesByShow.entries.chunked(MAX_SHOWS_PER_WRITE).forEach { chunk ->
            request("POST", "sync/watched", body = watchedBody(emptyList(), chunk.associate { it.key to it.value }))
        }
    }

    override suspend fun pullWatchlist(): List<SyncIdentity> {
        val out = ArrayList<SyncIdentity>()
        var cursor: String? = null
        var pages = 0
        do {
            val params = buildMap {
                put("limit", PAGE_LIMIT.toString())
                cursor?.let { put("cursor", it) }
            }
            val page = MdbJson.decodeFromString(MdbWatchlistPage.serializer(), request("GET", "watchlist/items", params))
            page.movies.forEach { out += SyncIdentity(MediaType.MOVIE, it.ids.toExternal()) }
            page.shows.forEach { out += SyncIdentity(MediaType.SHOW, it.ids.toExternal()) }
            cursor = page.pagination?.takeIf { it.hasMore }?.nextCursor
            pages++
        } while (cursor != null && pages < MAX_PAGES)
        return out.filter { it.isUsable }
    }

    override suspend fun addToWatchlist(identity: SyncIdentity) = changeWatchlist(identity, "add")

    override suspend fun removeFromWatchlist(identity: SyncIdentity) = changeWatchlist(identity, "remove")

    private suspend fun changeWatchlist(identity: SyncIdentity, action: String) {
        if (identity.ids.isEmpty) return
        val key = if (identity.type == MediaType.MOVIE) "movies" else "shows"
        val body = buildJsonObject {
            put(key, buildJsonArray { add(buildJsonObject { put("ids", identity.ids.toJson()) }) })
        }.toString()
        request("POST", "watchlist/items/$action", body = body)
    }

    override suspend fun scrobble(event: ScrobbleEvent) {
        val path = when (event.action) {
            ScrobbleEvent.Action.START -> "scrobble/start"
            ScrobbleEvent.Action.PAUSE -> "scrobble/pause"
            ScrobbleEvent.Action.STOP -> "scrobble/stop"
        }
        request("POST", path, body = scrobbleBody(event) ?: return)
    }

    /** GET /{imdb|tmdb}/{movie|show}/{id}: the title's scores from every site MDBList tracks. */
    override suspend fun ratings(identity: SyncIdentity): List<tv.halko.app.core.model.Rating> {
        val type = when (identity.type) {
            MediaType.MOVIE -> "movie"
            MediaType.SHOW -> "show"
            else -> return emptyList()
        }
        val (provider, id) = identity.ids.imdb?.let { "imdb" to it }
            ?: identity.ids.tmdb?.let { "tmdb" to it.toString() }
            ?: return emptyList()
        val media = MdbJson.decodeFromString(MdbMedia.serializer(), request("GET", "$provider/$type/$id"))
        return mdbRatings(media.ratings)
    }

    private suspend fun request(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: String? = null,
    ): String = http.request(method, path, params, body)

    companion object {
        const val KIND = "mdblist"
        private const val PAGE_LIMIT = 1000
        private const val MAX_PAGES = 50
        private const val MAX_ITEMS_PER_WRITE = 500
        private const val MAX_SHOWS_PER_WRITE = 200

        internal fun MdbIds.toExternal() = ExternalIds(imdb = imdb?.takeIf { it.isNotBlank() }, tmdb = tmdb?.takeIf { it > 0 }, tvdb = tvdb?.takeIf { it > 0 })

        private fun ExternalIds.toJson(): JsonObject = buildJsonObject {
            imdb?.let { put("imdb", it) }
            tmdb?.let { put("tmdb", it) }
            tvdb?.let { put("tvdb", it) }
        }

        internal fun timestamp(value: String?): Long? =
            value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

        /** { movies: [{ids, watched_at}], shows: [{ids, seasons: [{number, episodes: [{number, watched_at}]}]}] } */
        internal fun watchedBody(movies: List<SyncEntry>, shows: Map<ExternalIds, List<SyncEntry>>): String = buildJsonObject {
            if (movies.isNotEmpty()) {
                put("movies", buildJsonArray {
                    movies.forEach { m ->
                        add(buildJsonObject {
                            put("ids", m.identity.ids.toJson())
                            put("watched_at", Instant.ofEpochMilli(m.watchedAtEpochMs).toString())
                        })
                    }
                })
            }
            if (shows.isNotEmpty()) {
                put("shows", buildJsonArray {
                    shows.forEach { (ids, episodes) ->
                        add(buildJsonObject {
                            put("ids", ids.toJson())
                            put("seasons", buildJsonArray {
                                episodes.groupBy { it.identity.season }.toSortedMap(compareBy { it ?: 0 }).forEach { (season, eps) ->
                                    add(buildJsonObject {
                                        put("number", season ?: 0)
                                        put("episodes", buildJsonArray {
                                            eps.forEach { e ->
                                                add(buildJsonObject {
                                                    put("number", e.identity.episode ?: 0)
                                                    put("watched_at", Instant.ofEpochMilli(e.watchedAtEpochMs).toString())
                                                })
                                            }
                                        })
                                    })
                                }
                            })
                        })
                    }
                })
            }
        }.toString()

        /** MDBList accepts progress with at most two decimals (five digits in total). */
        internal fun scrobbleBody(event: ScrobbleEvent): String? {
            val identity = event.identity
            if (!identity.isUsable) return null
            val progress = (event.progressPercent.coerceIn(0f, 100f) * 100).roundToInt() / 100.0
            return buildJsonObject {
                put("progress", progress)
                when (identity.type) {
                    MediaType.MOVIE -> putJsonObject("movie") { put("ids", identity.ids.toJson()) }
                    else -> putJsonObject("show") {
                        put("ids", identity.ids.toJson())
                        putJsonObject("season") {
                            put("number", identity.season ?: 0)
                            putJsonObject("episode") { put("number", identity.episode ?: 0) }
                        }
                    }
                }
            }.toString()
        }
    }
}

@Serializable
internal data class MdbMedia(val ratings: List<MdbRating> = emptyList())

@Serializable
internal data class MdbRating(val source: String = "", val value: Double? = null)

/** MDBList's sources in Halko's terms; sources Halko doesn't show are dropped, as are empty scores. */
internal fun mdbRatings(list: List<MdbRating>): List<tv.halko.app.core.model.Rating> = list.mapNotNull { r ->
    val value = r.value?.takeIf { it > 0 } ?: return@mapNotNull null
    val source = when (r.source.lowercase()) {
        "imdb" -> tv.halko.app.core.model.Rating.Source.IMDB
        "tomatoes" -> tv.halko.app.core.model.Rating.Source.RT_CRITIC
        "popcorn", "tomatoesaudience" -> tv.halko.app.core.model.Rating.Source.RT_AUDIENCE
        "tmdb" -> tv.halko.app.core.model.Rating.Source.TMDB
        "metacritic" -> tv.halko.app.core.model.Rating.Source.METACRITIC
        "letterboxd" -> tv.halko.app.core.model.Rating.Source.LETTERBOXD
        "trakt" -> tv.halko.app.core.model.Rating.Source.TRAKT
        else -> return@mapNotNull null
    }
    // MDBList gives TMDB as a percentage; Halko shows it out of 10.
    val scaled = if (source == tv.halko.app.core.model.Rating.Source.TMDB && value > 10) value / 10 else value
    tv.halko.app.core.model.Rating(source, scaled.toFloat())
}.distinctBy { it.source }

