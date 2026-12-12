// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.simkl

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.SyncService
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
import kotlin.math.roundToInt

/** Simkl sends some ids as numbers and others as text. */
@Serializable
internal data class SimklIds(val imdb: String? = null, val tmdb: String? = null, val tvdb: String? = null)

@Serializable
internal data class SimklMedia(val ids: SimklIds = SimklIds())

@Serializable
internal data class SimklEpisode(val number: Int = 0, @SerialName("watched_at") val watchedAt: String? = null)

@Serializable
internal data class SimklSeason(val number: Int = 0, val episodes: List<SimklEpisode> = emptyList())

@Serializable
internal data class SimklItem(
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
    @SerialName("anime_type") val animeType: String? = null,
    val movie: SimklMedia? = null,
    val show: SimklMedia? = null,
    val seasons: List<SimklSeason> = emptyList(),
)

@Serializable
internal data class SimklItems(
    val movies: List<SimklItem> = emptyList(),
    val shows: List<SimklItem> = emptyList(),
    val anime: List<SimklItem> = emptyList(),
)

@Serializable
internal data class SimklActivities(val all: String? = null)

@Serializable
internal data class SimklSettings(val user: SimklUser = SimklUser())

@Serializable
internal data class SimklUser(val name: String? = null)

/**
 * Simkl (api.simkl.com) for a signed-in viewer. [token] supplies the current access token, refreshing as needed.
 * Simkl asks apps to check what changed before reading the library, so keep one instance around.
 */
class SimklSyncService(
    client: OkHttpClient,
    app: SimklApp,
    private val token: suspend () -> String,
    apiUrl: HttpUrl = "https://api.simkl.com".toHttpUrl(),
    private val lockWaitMs: Long = SCROBBLE_LOCK_MS,
) : SyncService {

    override val kind = KIND

    private val http = SimklHttp(client, apiUrl, app)

    private var watchlist: Pair<String?, List<SyncIdentity>>? = null

    override suspend fun accountName(): String =
        SimklJson.decodeFromString(SimklSettings.serializer(), call("GET", "users/settings")).user.name ?: "Simkl"

    /**
     * Watched movies and episodes. Anime series are left out: Simkl numbers their seasons differently from the
     * media servers, so matching them by number would mark the wrong episodes.
     */
    override suspend fun pullWatched(sinceEpochMs: Long?): List<SyncEntry> {
        if (sinceEpochMs != null) {
            // Skipped only on a date that says nothing changed: a missing or unreadable one reads the library.
            val changed = changedAt()?.let(::instant)
            if (changed != null && changed < sinceEpochMs) return emptyList()
        }
        val params = buildMap {
            put("extended", "full")
            put("episode_watched_at", "yes")
            sinceEpochMs?.let { put("date_from", Instant.ofEpochMilli(it).toString()) }
        }
        return watched(items(call("GET", "sync/all-items", params)), sinceEpochMs)
    }

    override suspend fun pushWatched(entries: List<SyncEntry>) {
        entries.filter { it.identity.isUsable }.chunked(MAX_PER_WRITE).forEach {
            call("POST", "sync/history", body = historyBody(it))
        }
    }

    override suspend fun pullWatchlist(): List<SyncIdentity> {
        val changed = changedAt()
        // Kept only while Simkl gives the same date of last change: with none, the list is read again, since a removal
        // here takes the title's history with it.
        watchlist?.let { (at, list) -> if (at != null && instant(at) != null && at == changed) return list }
        val params = mapOf("extended" to "ids_only")
        val movies = items(call("GET", "sync/all-items/movies/plantowatch", params)).movies
        val shows = items(call("GET", "sync/all-items/shows/plantowatch", params)).shows
        val list = (
            movies.mapNotNull { item -> item.movie?.let { SyncIdentity(MediaType.MOVIE, it.ids.external()) } } +
                shows.mapNotNull { item -> item.show?.let { SyncIdentity(MediaType.SHOW, it.ids.external()) } }
            ).filter { it.isUsable }
        watchlist = changed to list
        return list
    }

    override suspend fun addToWatchlist(identity: SyncIdentity) {
        if (identity.ids.isEmpty) return
        call("POST", "sync/add-to-list", body = listBody(identity, to = "plantowatch"))
        watchlist = null
    }

    /**
     * Simkl's only removal takes a title out of the library altogether, watch history included, so it's used
     * only for a title that is on the plan-to-watch list.
     */
    override suspend fun removeFromWatchlist(identity: SyncIdentity) {
        if (pullWatchlist().none(identity::matches)) return
        call("POST", "sync/history/remove", body = listBody(identity, to = null))
        watchlist = null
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
        } catch (e: SimklHttpException) {
            when {
                e.code == 409 -> Unit
                // Simkl locks scrobbling briefly after a call. Only the stop, which records the watch, is worth waiting for.
                e.error.equals("RATE_LIMIT", ignoreCase = true) -> if (event.action == ScrobbleEvent.Action.STOP) {
                    delay(lockWaitMs)
                    call("POST", path, body = body)
                }
                else -> throw e
            }
        }
    }

    private suspend fun changedAt(): String? {
        val body = call("GET", "sync/activities")
        if (body.isBlank() || body.trim() == "null") return null
        // An answer of another shape is no date: the caller reads the library rather than skipping it.
        return runCatching { SimklJson.decodeFromString(SimklActivities.serializer(), body).all }.getOrNull()
    }

    private fun items(body: String): SimklItems =
        if (body.isBlank() || body.trim() == "null" || body.trim() == "[]") SimklItems()
        else SimklJson.decodeFromString(SimklItems.serializer(), body)

    private suspend fun call(method: String, path: String, params: Map<String, String> = emptyMap(), body: String? = null): String =
        try {
            http.request(method, path, params, body, token())
        } catch (e: SimklHttpException) {
            if (e.code == 401) throw SignInExpiredException("Sign in to Simkl again.")
            throw e
        }

    companion object {
        const val KIND = "simkl"
        private const val MAX_PER_WRITE = 100
        private const val SCROBBLE_LOCK_MS = 21_000L

        /** `1970-01-01T00:00:01Z`, Simkl's "Very long time ago". */
        private const val UNKNOWN_DATE_MS = 1_000L

        private fun instant(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()

        internal fun SimklIds.external() = ExternalIds(
            imdb = imdb?.takeIf { it.isNotBlank() },
            tmdb = tmdb?.toLongOrNull()?.takeIf { it > 0 },
            tvdb = tvdb?.toLongOrNull()?.takeIf { it > 0 },
        )

        private fun ExternalIds.json(): JsonObject = buildJsonObject {
            imdb?.let { put("imdb", it) }
            tmdb?.let { put("tmdb", it) }
            tvdb?.let { put("tvdb", it) }
        }

        internal fun watched(items: SimklItems, sinceEpochMs: Long?): List<SyncEntry> {
            val out = ArrayList<SyncEntry>()
            fun add(identity: SyncIdentity, at: String?) {
                val time = at?.let(::instant) ?: return
                // Simkl dates a watch the viewer doesn't remember "a very long time ago": it was marked since the last sync
                // (date_from), so it counts, however old its date.
                val recent = sinceEpochMs == null || time >= sinceEpochMs || time == UNKNOWN_DATE_MS
                if (identity.isUsable && recent) out += SyncEntry(identity, time)
            }
            items.movies.forEach { item -> item.movie?.let { add(SyncIdentity(MediaType.MOVIE, it.ids.external()), item.lastWatchedAt) } }
            items.anime.filter { it.animeType.equals("movie", ignoreCase = true) }.forEach { item ->
                (item.show ?: item.movie)?.let { add(SyncIdentity(MediaType.MOVIE, it.ids.external()), item.lastWatchedAt) }
            }
            items.shows.forEach { item ->
                val show = item.show ?: return@forEach
                item.seasons.forEach { season ->
                    season.episodes.filter { it.number > 0 }.forEach { episode ->
                        add(SyncIdentity(MediaType.EPISODE, show.ids.external(), season.number, episode.number), episode.watchedAt)
                    }
                }
            }
            return out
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

        internal fun listBody(identity: SyncIdentity, to: String?): String = buildJsonObject {
            val key = if (identity.type == MediaType.MOVIE) "movies" else "shows"
            put(key, buildJsonArray {
                add(buildJsonObject {
                    to?.let { put("to", it) }
                    put("ids", identity.ids.json())
                })
            })
        }.toString()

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
