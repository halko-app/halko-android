// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.plainText
import tv.halko.app.provider.ProviderException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate

class TmdbHttpException(val code: Int) : IOException("TMDB returned HTTP $code")

internal val TmdbJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** A title from TMDB, shown on Discover. */
data class DiscoverTitle(
    val tmdbId: Long,
    val type: MediaType,
    val title: String,
    val year: Int?,
    val overview: String?,
    val poster: String?,
    val backdrop: String?,
    /** TMDB vote average, 0–10. */
    val rating: Double?,
    /** The release or first air date, "2027-05-14", when TMDB has one. */
    val released: String? = null,
    /** TMDB's popularity score: higher is more popular. */
    val popularity: Double? = null,
)

/** A film's takings and cost, in US dollars, where TMDB has them. */
data class BoxOffice(val revenue: Long?, val budget: Long?) {
    /** Takings less cost; null unless both are known. */
    val profit: Long? get() = if (revenue != null && budget != null) revenue - budget else null
}

data class StreamingService(
    val id: Int,
    val name: String,
    val logo: String?,
    /** Set when the service is from another region (see [TmdbClient.EXTRA_REGIONS]): its titles are looked up there. */
    val region: String? = null,
    /** A well-known service, shown in Discover until the user chooses otherwise. */
    val featured: Boolean = false,
    /** The service's home country (known for well-known services), such as "US" or "GB". */
    val origin: String? = null,
    /**
     * Discover tags the service with its catalogue's country only when that isn't the service's home country and
     * another version of the service is listed too (set by [TmdbClient.catalogue]).
     */
    val showRegion: Boolean = false,
    /** Its place in the catalogue, most popular first (set by [TmdbClient.catalogue]). */
    val rank: Int = Int.MAX_VALUE,
) {
    /** The catalogue's country as people say it ("UK" for TMDB's "GB"), when Discover shows it. */
    val regionLabel: String? get() = region?.takeIf { showRegion }?.let(::countryCode)

    /**
     * The country on a Services card: set for every service whose titles come from another country's catalogue
     * ("CA", or "UK" for TMDB's "GB"), so the viewer knows it isn't a local service.
     */
    val countryTag: String? get() = region?.let(::countryCode)

    /** The name, with the catalogue's country when Discover shows it: "Service name (US)". */
    val label: String get() = regionLabel?.let { "$name ($it)" } ?: name

    /** "From the US", "From Australia": the home country, for Settings › Discover › Streaming services. */
    val originLabel: String? get() = origin?.let { "From ${countryName(it)}" }

    companion object {
        /** TMDB's region code as people write it: "UK" for "GB". */
        fun countryCode(code: String) = if (code == "GB") "UK" else code

        fun countryName(code: String) = when (code) {
            "US" -> "the US"
            "GB" -> "the UK"
            "CA" -> "Canada"
            "NZ" -> "New Zealand"
            "AU" -> "Australia"
            "IE" -> "Ireland"
            else -> code
        }
    }
}

/** How a streaming service's titles are picked for a row. */
enum class ServiceSort { TRENDING, POPULAR, NEWEST, TOP_RATED }

/** Genres with the same TMDB id for films and shows, used for a service page's genre rows. */
enum class ServiceGenre(val tmdbId: Int, val label: String) {
    COMEDY(35, "Comedy"),
    DRAMA(18, "Drama"),
    CRIME(80, "Crime"),
    DOCUMENTARY(99, "Documentaries"),
}

/** Where a title can be watched in the user's region. */
data class WatchOptions(
    val subscription: List<StreamingService> = emptyList(),
    val rent: List<StreamingService> = emptyList(),
    val buy: List<StreamingService> = emptyList(),
    /** TMDB's JustWatch-powered page for the title. */
    val link: String? = null,
)

data class TitleDetail(
    val title: DiscoverTitle,
    val imdbId: String?,
    val tvdbId: Long?,
    val genres: List<String>,
    val runtimeMinutes: Int?,
    val watch: WatchOptions,
    /** Title artwork (transparent logo), English or language-neutral. */
    val logo: String? = null,
    val tagline: String? = null,
    val cast: List<CastCredit> = emptyList(),
    /** Directors for a film, creators for a show. */
    val directors: List<String> = emptyList(),
    /** TMDB's "more like this". */
    val recommendations: List<DiscoverTitle> = emptyList(),
    /** YouTube video id of the official trailer, when TMDB lists one. */
    val trailerYoutubeId: String? = null,
    /** Every country's watch providers, from the same reply (for "Watch on" with the viewer's services). */
    val providers: WatchProviders = WatchProviders.NONE,
)

/** A person's page: who they are and the films and shows they're in, most popular first. */
data class PersonDetail(
    val id: Long,
    val name: String,
    val photo: String?,
    val biography: String?,
    val knownFor: String?,
    val credits: List<DiscoverTitle>,
)

data class CastCredit(val personId: Long, val name: String, val character: String?, val photo: String?)

@Serializable
internal data class TmdbResult(
    val id: Long? = null,
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    val popularity: Double? = null,
    /** On a person's credits: the role, or the crew job. */
    val character: String? = null,
    val job: String? = null,
)

@Serializable
internal data class TmdbPage(val results: List<TmdbResult> = emptyList())

/** A chart page (results) or a v3 list (name and items). */
@Serializable
internal data class TmdbListPage(
    val name: String? = null,
    val items: List<TmdbResult> = emptyList(),
    val results: List<TmdbResult> = emptyList(),
    @SerialName("total_pages") val totalPages: Int? = null,
)

@Serializable
internal data class TmdbFind(
    @SerialName("movie_results") val movies: List<TmdbResult> = emptyList(),
    @SerialName("tv_results") val shows: List<TmdbResult> = emptyList(),
)

@Serializable
internal data class TmdbProvider(
    @SerialName("provider_id") val id: Int,
    @SerialName("provider_name") val name: String,
    @SerialName("logo_path") val logoPath: String? = null,
    @SerialName("display_priorities") val priorities: Map<String, Int> = emptyMap(),
    @SerialName("display_priority") val priority: Int? = null,
)

@Serializable
internal data class TmdbProviders(val results: List<TmdbProvider> = emptyList())

@Serializable
internal data class TmdbGenre(val name: String)

@Serializable
internal data class TmdbExternalIds(@SerialName("imdb_id") val imdbId: String? = null, @SerialName("tvdb_id") val tvdbId: Long? = null)

@Serializable
internal data class TmdbRegionProviders(
    val link: String? = null,
    val flatrate: List<TmdbProvider> = emptyList(),
    val rent: List<TmdbProvider> = emptyList(),
    val buy: List<TmdbProvider> = emptyList(),
    val free: List<TmdbProvider> = emptyList(),
    val ads: List<TmdbProvider> = emptyList(),
)

/** An episode's air date from TMDB, for servers that don't keep a calendar. */
data class TmdbAiring(val season: Int, val episode: Int, val name: String?, val airDate: String)

/**
 * TMDB (api.themoviedb.org) with the user's own credentials: either a v3 API key
 * (sent as `api_key`) or a v4 read access token (sent as a Bearer token).
 */
class TmdbClient(
    private val client: OkHttpClient,
    private val credential: String,
    /** ISO 3166-1 country, e.g. "AU": decides streaming services and release dates. */
    val region: String,
    private val language: String = "en-US",
    private val base: HttpUrl = "https://api.themoviedb.org/3".toHttpUrl(),
) {
    /** v4 read tokens are JWTs; v3 keys are 32 hex characters. */
    private val isBearer = credential.count { it == '.' } == 2

    suspend fun trending(window: String = "week"): List<DiscoverTitle> =
        page("trending/all/$window").mapNotNull { it.toTitle(null) }

    suspend fun popular(type: MediaType): List<DiscoverTitle> =
        page("${path(type)}/popular", mapOf("region" to region)).mapNotNull { it.toTitle(type) }

    /** Movies and shows matching [query] (people are skipped). */
    suspend fun search(query: String): List<DiscoverTitle> =
        page("search/multi", mapOf("query" to query, "include_adult" to "false")).mapNotNull { it.toTitle(null) }

    suspend fun upcomingMovies(): List<DiscoverTitle> =
        page("movie/upcoming", mapOf("region" to region)).mapNotNull { it.toTitle(MediaType.MOVIE) }

    /**
     * The titles of a chart in [CHARTS] (up to [CHART_PAGES] pages) or of a public list (`list/{id}`), for online
     * lists. People are skipped.
     */
    suspend fun listTitles(ref: String, max: Int = 500): List<ListedTitle> {
        val out = ArrayList<ListedTitle>()
        val isList = ref.startsWith("list/")
        val fallback = when {
            ref.startsWith("movie/") -> MediaType.MOVIE
            ref.startsWith("tv/") -> MediaType.SHOW
            else -> null
        }
        var page = 1
        while (true) {
            val body = TmdbJson.decodeFromString(TmdbListPage.serializer(), get(ref, mapOf("page" to page.toString())))
            out += (if (isList) body.items else body.results).mapNotNull { it.toListed(fallback) }
            val last = minOf(body.totalPages ?: 1, if (isList) LIST_PAGES else CHART_PAGES)
            if (out.size >= max || page >= last) break
            page++
        }
        return out.take(max)
    }

    /** A public list's name (`list/{id}`). */
    suspend fun listName(ref: String): String? =
        TmdbJson.decodeFromString(TmdbListPage.serializer(), get(ref)).name?.takeIf { it.isNotBlank() }

    /** The TMDB id of the film or show with IMDb id [imdb]. */
    suspend fun imdbToTmdb(imdb: String): Pair<MediaType, Long>? {
        val found = TmdbJson.decodeFromString(TmdbFind.serializer(), get("find/$imdb", mapOf("external_source" to "imdb_id")))
        return found.movies.firstNotNullOfOrNull { it.id }?.let { MediaType.MOVIE to it }
            ?: found.shows.firstNotNullOfOrNull { it.id }?.let { MediaType.SHOW to it }
    }

    /** Titles included with one streaming service in the region (or the service's own region), sorted by [sort], optionally in one [genre]. */
    suspend fun onService(
        service: StreamingService,
        type: MediaType,
        sort: ServiceSort = ServiceSort.POPULAR,
        genre: Int? = null,
    ): List<DiscoverTitle> = page("discover/${path(type)}", serviceParams(service.id, type, sort, genre, service.region ?: region, LocalDate.now()))
        .mapNotNull { it.toTitle(type) }

    /**
     * The region's services in TMDB's display order (the first [limit], plus any well-known one further down), then
     * the well-known services of [EXTRA_REGIONS] the region doesn't have.
     */
    suspend fun services(limit: Int = Int.MAX_VALUE): List<StreamingService> {
        suspend fun providers(r: String) =
            TmdbJson.decodeFromString(TmdbProviders.serializer(), get("watch/providers/tv", mapOf("watch_region" to r))).results
        val regional = providers(region)
        val foreign = EXTRA_REGIONS.filter { it != region }.associateWith { r ->
            try {
                providers(r)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList() // the region's own list still works without them
            }
        }
        return catalogue(regional, foreign, region, limit)
    }

    suspend fun detail(type: MediaType, tmdbId: Long): TitleDetail {
        val body = get(
            "${path(type)}/$tmdbId",
            mapOf(
                "append_to_response" to "external_ids,watch/providers,images,credits,recommendations,videos",
                "include_image_language" to "en,null",
            ),
        )
        val json = TmdbJson.parseToJsonElement(body).jsonObject
        val result = TmdbJson.decodeFromJsonElement(TmdbResult.serializer(), json)
        val external = json["external_ids"]?.let { TmdbJson.decodeFromJsonElement(TmdbExternalIds.serializer(), it) }
        val genres = json["genres"]?.let { TmdbJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(TmdbGenre.serializer()), it) }
            .orEmpty().map { it.name }
        val runtime = (json["runtime"] ?: (json["episode_run_time"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull())
            ?.toString()?.toIntOrNull()
        val allRegions = (json["watch/providers"] as? JsonObject)?.get("results") as? JsonObject
        val regional = allRegions?.get(region)
            ?.let { TmdbJson.decodeFromJsonElement(TmdbRegionProviders.serializer(), it) }
        return TitleDetail(
            title = result.toTitle(type) ?: throw ProviderException("TMDB didn't send the title."),
            imdbId = external?.imdbId?.takeIf { it.isNotBlank() },
            tvdbId = external?.tvdbId,
            genres = genres,
            runtimeMinutes = runtime,
            watch = WatchOptions(
                subscription = regional?.flatrate.orEmpty().map { it.toService() },
                rent = regional?.rent.orEmpty().map { it.toService() },
                buy = regional?.buy.orEmpty().map { it.toService() },
                link = regional?.link,
            ),
            logo = pickLogo(json),
            tagline = plainText(json["tagline"]?.jsonPrimitive?.contentOrNull)?.takeIf { it.isNotBlank() },
            cast = cast(json),
            directors = directors(json, type),
            recommendations = (json["recommendations"] as? JsonObject)?.get("results")
                ?.let { TmdbJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(TmdbResult.serializer()), it) }
                .orEmpty().mapNotNull { it.toTitle(type) },
            trailerYoutubeId = trailer(json),
            providers = parseWatchProviders(allRegions),
        )
    }

    /** Where a title can be watched, every country in one reply: the one request a library title page makes. */
    suspend fun watchProviders(type: MediaType, tmdbId: Long): WatchProviders =
        parseWatchProviders(TmdbJson.parseToJsonElement(get("${path(type)}/$tmdbId/watch/providers")).jsonObject["results"] as? JsonObject)

    /** A show's last aired and next episode, when TMDB knows them. */
    suspend fun airings(tmdbId: Long): List<TmdbAiring> {
        val json = TmdbJson.parseToJsonElement(get("tv/$tmdbId")).jsonObject
        return listOf("last_episode_to_air", "next_episode_to_air").mapNotNull { key ->
            val e = json[key] as? JsonObject ?: return@mapNotNull null
            val date = e["air_date"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 10 } ?: return@mapNotNull null
            TmdbAiring(
                season = e["season_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null,
                episode = e["episode_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null,
                name = e["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                airDate = date,
            )
        }
    }

    /** The best TMDB match for a person's name, for cast lists from servers (which carry names, not TMDB ids). */
    suspend fun findPerson(name: String): Long? {
        val body = get("search/person", mapOf("query" to name))
        val results = TmdbJson.parseToJsonElement(body).jsonObject["results"] as? kotlinx.serialization.json.JsonArray
        return results.orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull.equals(name, ignoreCase = true) }
            ?.let { it["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() }
            ?: (results?.firstOrNull() as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    }

    /** A film's box office and budget; zeros (TMDB's "unknown") read as null. */
    suspend fun boxOffice(movieId: Long): BoxOffice {
        val json = TmdbJson.parseToJsonElement(get("movie/$movieId")).jsonObject
        fun money(key: String) = json[key]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 }
        return BoxOffice(revenue = money("revenue"), budget = money("budget"))
    }

    /**
     * When a title is out, "2027-05-14": a film's first home release (digital or disc) where TMDB has one, otherwise
     * its first cinema release; a show's first air date. Null when TMDB has no date.
     */
    suspend fun releaseDate(type: MediaType, id: Long): String? = if (type == MediaType.MOVIE) {
        parseFilmRelease(TmdbJson.parseToJsonElement(get("movie/$id/release_dates")).jsonObject)
    } else {
        TmdbJson.parseToJsonElement(get("tv/$id")).jsonObject["first_air_date"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    suspend fun person(id: Long): PersonDetail =
        parsePerson(TmdbJson.parseToJsonElement(get("person/$id", mapOf("append_to_response" to "combined_credits"))).jsonObject)

    /** Validates the credential. */
    suspend fun check() {
        try {
            get("configuration")
        } catch (e: TmdbHttpException) {
            if (e.code == 401) throw ProviderException("TMDB rejected the API key.", e)
            throw e
        }
    }

    private suspend fun page(path: String, params: Map<String, String> = emptyMap()): List<TmdbResult> =
        TmdbJson.decodeFromString(TmdbPage.serializer(), get(path, params)).results

    private suspend fun get(path: String, params: Map<String, String> = emptyMap()): String {
        val url = base.newBuilder().addPathSegments(path).apply {
            addQueryParameter("language", language)
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!isBearer) addQueryParameter("api_key", credential)
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").apply {
            if (isBearer) header("Authorization", "Bearer $credential")
        }.build()
        return runInterruptible(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                // The URL may carry the key, so it never goes into the error.
                if (!response.isSuccessful) throw TmdbHttpException(response.code)
                response.body.string()
            }
        }
    }

    companion object {
        private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"
        private const val CHART_PAGES = 5
        private const val LIST_PAGES = 25

        /** TMDB's charts offered as suggestions: ref to name. */
        val CHARTS: List<Pair<String, String>> = listOf(
            "trending/all/week" to "Trending this week",
            "movie/top_rated" to "Top rated films",
            "tv/top_rated" to "Top rated shows",
            "movie/popular" to "Popular films",
            "tv/popular" to "Popular shows",
        )

        internal fun TmdbResult.toListed(fallback: MediaType?): ListedTitle? {
            val type = when (mediaType) {
                "movie" -> MediaType.MOVIE
                "tv" -> MediaType.SHOW
                null -> fallback ?: return null
                else -> return null
            }
            return ListedTitle(type, ExternalIds(tmdb = id ?: return null), title ?: name, (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull())
        }

        private fun path(type: MediaType) = if (type == MediaType.MOVIE) "movie" else "tv"

        internal fun TmdbResult.toTitle(fallback: MediaType?): DiscoverTitle? {
            val type = when (mediaType) {
                "movie" -> MediaType.MOVIE
                "tv" -> MediaType.SHOW
                null -> fallback ?: return null
                else -> return null // people
            }
            val date = releaseDate ?: firstAirDate
            return DiscoverTitle(
                tmdbId = id ?: return null,
                type = type,
                title = title ?: name ?: return null,
                year = date?.take(4)?.toIntOrNull(),
                overview = plainText(overview)?.takeIf { it.isNotBlank() },
                poster = posterPath?.let { "${IMAGE_BASE}w342$it" },
                backdrop = backdropPath?.let { "${IMAGE_BASE}w1280$it" },
                rating = voteAverage?.takeIf { it > 0 },
                released = date?.takeIf { it.isNotBlank() },
                popularity = popularity,
            )
        }

        /** TMDB's release types: 2 and 3 are cinema (limited, wide), 4 and 5 home (digital, disc). */
        internal fun parseFilmRelease(json: JsonObject): String? {
            val cinema = ArrayList<String>()
            val home = ArrayList<String>()
            (json["results"] as? kotlinx.serialization.json.JsonArray).orEmpty().forEach { country ->
                ((country as? JsonObject)?.get("release_dates") as? kotlinx.serialization.json.JsonArray).orEmpty().forEach { r ->
                    val o = r as? JsonObject ?: return@forEach
                    val date = o["release_date"]?.jsonPrimitive?.contentOrNull?.take(10)?.takeIf { it.length == 10 } ?: return@forEach
                    when (o["type"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()) {
                        2, 3 -> cinema += date
                        4, 5 -> home += date
                    }
                }
            }
            return home.minOrNull() ?: cinema.minOrNull()
        }

        /** [today] as "2026-12-08": work still to come is kept even before it has a poster. */
        internal fun parsePerson(json: JsonObject, today: String = java.time.LocalDate.now().toString()): PersonDetail {
            val credits = json["combined_credits"] as? JsonObject
            fun list(key: String) = (credits?.get(key) as? kotlinx.serialization.json.JsonArray)
                ?.let { TmdbJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(TmdbResult.serializer()), it) }
                .orEmpty()
            // Acting roles, plus directing; talk shows and award ceremonies (no poster) are left out.
            val all = list("cast") + list("crew").filter { it.job == "Director" }
            val titles = all.sortedByDescending { it.popularity ?: 0.0 }
                .mapNotNull { it.toTitle(null) }
                .filter { it.poster != null || (it.released != null && it.released > today) }
                .distinctBy { "${it.type}:${it.tmdbId}" }
            return PersonDetail(
                id = json["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0,
                name = json["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                photo = json["profile_path"]?.jsonPrimitive?.contentOrNull?.let { "${IMAGE_BASE}h632$it" },
                biography = plainText(json["biography"]?.jsonPrimitive?.contentOrNull)?.takeIf { it.isNotBlank() },
                knownFor = json["known_for_department"]?.jsonPrimitive?.contentOrNull,
                credits = titles,
            )
        }

        /** English logo first, then a language-neutral one. */
        internal fun pickLogo(json: JsonObject): String? {
            val logos = (json["images"] as? JsonObject)?.get("logos") as? kotlinx.serialization.json.JsonArray ?: return null
            val entries = logos.mapNotNull { it as? JsonObject }
            val best = entries.firstOrNull { it["iso_639_1"]?.jsonPrimitive?.contentOrNull == "en" }
                ?: entries.firstOrNull { it["iso_639_1"]?.jsonPrimitive?.contentOrNull == null }
            return best?.get("file_path")?.jsonPrimitive?.contentOrNull?.let { "${IMAGE_BASE}w500$it" }
        }

        internal fun cast(json: JsonObject, limit: Int = 20): List<CastCredit> {
            val list = ((json["credits"] as? JsonObject)?.get("cast") as? kotlinx.serialization.json.JsonArray).orEmpty()
            return list.mapNotNull { it as? JsonObject }.take(limit).mapNotNull { c ->
                val id = c["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val name = c["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                CastCredit(
                    personId = id,
                    name = name,
                    character = c["character"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    photo = c["profile_path"]?.jsonPrimitive?.contentOrNull?.let { "${IMAGE_BASE}w185$it" },
                )
            }
        }

        internal fun directors(json: JsonObject, type: MediaType): List<String> {
            if (type != MediaType.MOVIE) {
                val creators = json["created_by"] as? kotlinx.serialization.json.JsonArray
                return creators.orEmpty().mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            }
            val crew = ((json["credits"] as? JsonObject)?.get("crew") as? kotlinx.serialization.json.JsonArray).orEmpty()
            return crew.mapNotNull { it as? JsonObject }
                .filter { it["job"]?.jsonPrimitive?.contentOrNull == "Director" }
                .mapNotNull { it["name"]?.jsonPrimitive?.contentOrNull }
                .distinct()
        }

        /** The official YouTube trailer, else any YouTube trailer, else a teaser. */
        internal fun trailer(json: JsonObject): String? {
            val videos = ((json["videos"] as? JsonObject)?.get("results") as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .filter { it["site"]?.jsonPrimitive?.contentOrNull == "YouTube" }
            fun type(v: JsonObject) = v["type"]?.jsonPrimitive?.contentOrNull
            fun official(v: JsonObject) = v["official"]?.jsonPrimitive?.contentOrNull == "true"
            val pick = videos.firstOrNull { type(it) == "Trailer" && official(it) }
                ?: videos.firstOrNull { type(it) == "Trailer" }
                ?: videos.firstOrNull { type(it) == "Teaser" }
            return pick?.get("key")?.jsonPrimitive?.contentOrNull
        }

        private fun TmdbProvider.toService() = StreamingService(id, name, logoPath?.let { "${IMAGE_BASE}w92$it" })

        /**
         * English-language regions whose well-known services are offered everywhere, looked up in their own region
         * (the user's own region is skipped). Earlier regions win when a service is in more than one.
         */
        val EXTRA_REGIONS = listOf("US", "GB", "CA", "NZ", "AU")

        /**
         * Well-known services (by [serviceKey]): shown by default, never cut from the region's list, and the only ones
         * taken from [EXTRA_REGIONS].
         */
        private val FEATURED = listOf(
            // Most popular first: services from other regions are listed in this order.
            "netflix", "amazon prime video", "disney plus", "hbo max", "hulu", "paramount plus", "apple tv",
            "peacock", "crunchyroll", "bbc iplayer", "stan", "binge", "crave", "itvx", "channel 4", "now",
            "britbox", "foxtel now", "kayo sports", "abc iview", "sbs on demand", "cbc gem", "neon", "tvnz plus",
            "threenow",
        )
        private val FEATURED_RANK = FEATURED.withIndex().associate { (i, key) -> key to i }

        internal fun isFeatured(name: String) = serviceKey(name) in FEATURED_RANK

        /** Home countries of well-known services (by [serviceKey]). */
        private val ORIGINS = mapOf(
            "netflix" to "US", "amazon prime video" to "US", "disney plus" to "US", "apple tv" to "US",
            "hbo max" to "US", "hulu" to "US", "paramount plus" to "US", "peacock" to "US", "crunchyroll" to "US",
            "stan" to "AU", "binge" to "AU", "foxtel now" to "AU", "kayo sports" to "AU", "abc iview" to "AU",
            "sbs on demand" to "AU", "hayu" to "GB", "bbc iplayer" to "GB", "itvx" to "GB", "channel 4" to "GB",
            "now" to "GB", "britbox" to "GB", "crave" to "CA", "cbc gem" to "CA", "neon" to "NZ",
            "tvnz plus" to "NZ", "threenow" to "NZ",
        )

        internal fun originOf(name: String) = ORIGINS[serviceKey(name)]

        /**
         * The region's first [limit] services (in its own popularity order) and any featured ones after them, then
         * other regions' featured services, most popular first.
         */
        internal fun catalogue(
            regional: List<TmdbProvider>,
            foreign: Map<String, List<TmdbProvider>>,
            region: String,
            limit: Int,
        ): List<StreamingService> {
            val own = orderServices(regional, region).let { all ->
                all.filterIndexed { i, s -> i < limit || isFeatured(s.name) }
            }.map { it.copy(featured = isFeatured(it.name)) }
            val seen = own.mapTo(HashSet()) { serviceKey(it.name, it.id) }
            val extra = foreign.flatMap { (r, providers) ->
                orderServices(providers, r).filter { isFeatured(it.name) }.map { it.copy(region = r, featured = true) }
            }.filter { seen.add(serviceKey(it.name, it.id)) && own.none { o -> o.id == it.id } }
                .sortedBy { FEATURED_RANK[serviceKey(it.name, it.id)] ?: Int.MAX_VALUE }
            val all = (own + extra).map { it.copy(origin = originOf(it.name)) }
            val versions = all.groupingBy { serviceKey(it.name, it.id) }.eachCount()
            return all.mapIndexed { i, s ->
                val catalogue = s.region ?: region
                s.copy(showRegion = catalogue != s.origin && (versions[serviceKey(s.name, s.id)] ?: 0) > 1, region = s.region, rank = i)
            }
        }

        /**
         * The services to offer under "More services": streaming subscriptions only, well-known ones first (most
         * popular first), then the rest in the catalogue's order. [listed] is every service on the page, the viewer's
         * own included, so a kids version of one of them is left out (a "Kids" name beside the service it belongs to).
         *
         * TMDB's list of services doesn't say how each one is paid for (subscription, rent or buy, free), so shops and
         * the data source's own channels are told apart by name: see [isOffered].
         */
        fun moreServices(candidates: List<StreamingService>, listed: List<StreamingService>): List<StreamingService> {
            val keys = listed.mapTo(HashSet()) { serviceKey(it.name, it.id) }
            return candidates
                .filter { isOffered(it.name, keys) }
                .sortedWith(compareBy({ FEATURED_RANK[serviceKey(it.name, it.id)] ?: Int.MAX_VALUE }, { it.rank }))
        }

        /**
         * Whether a service is a subscription worth offering: not a shop that only rents and sells ([SHOPS], or a name
         * with "Store" or "Box Office" in it), not the data source's own free or paid channels, and not a kids version
         * of a service in [listedKeys].
         */
        internal fun isOffered(name: String, listedKeys: Set<String>): Boolean {
            // The name as written, without serviceKey's trimming of plan names (a shop's Premium plan isn't the shop).
            val plain = name.lowercase().replace(Regex("""[^\p{L}\p{M}\p{Nd}]+"""), " ").trim()
            if (plain in SHOPS || SHOP_WORDS.containsMatchIn(plain)) return false
            if ("justwatch" in plain.replace(" ", "")) return false
            val key = serviceKey(name)
            if (key.endsWith(" kids") && key.removeSuffix(" kids").trim() in listedKeys) return false
            return true
        }

        /** Shops that only rent and sell, whose names don't say so (lower case, words only). */
        private val SHOPS = setOf(
            "amazon video", "google play movies", "youtube", "apple itunes", "itunes", "rakuten tv", "fandango at home",
            "vudu", "chili", "redbox", "fetch tv",
        )
        private val SHOP_WORDS = Regex("""\b(store|box office)\b""")

        /** Region priority first, then global priority; one entry per service name. */
        internal fun orderServices(providers: List<TmdbProvider>, region: String): List<StreamingService> =
            providers
                .filterNot { it.name.contains("Amazon Channel", ignoreCase = true) || it.name.contains("Apple TV Channel", ignoreCase = true) }
                .sortedBy { it.priorities[region] ?: it.priority ?: Int.MAX_VALUE }
                .distinctBy { serviceKey(it.name, it.id) }
                .map { it.toService() }

        /** TMDB discover parameters for one service's titles (see [ServiceSort]). */
        internal fun serviceParams(
            serviceId: Int,
            type: MediaType,
            sort: ServiceSort,
            genre: Int?,
            region: String,
            today: LocalDate,
        ): Map<String, String> = buildMap {
            val movie = type == MediaType.MOVIE
            val dateField = if (movie) "primary_release_date" else "first_air_date"
            put("watch_region", region)
            put("with_watch_providers", serviceId.toString())
            put("with_watch_monetization_types", "flatrate")
            genre?.let { put("with_genres", it.toString()) }
            when (sort) {
                ServiceSort.POPULAR -> put("sort_by", "popularity.desc")
                // Popular among recent films, and shows with an episode in the last fortnight.
                ServiceSort.TRENDING -> {
                    put("sort_by", "popularity.desc")
                    if (movie) put("primary_release_date.gte", today.minusDays(180).toString())
                    else put("air_date.gte", today.minusDays(14).toString())
                }
                ServiceSort.NEWEST -> {
                    put("sort_by", "$dateField.desc")
                    put("$dateField.lte", today.toString())
                    put("vote_count.gte", "10")
                }
                ServiceSort.TOP_RATED -> {
                    put("sort_by", "vote_average.desc")
                    put("vote_count.gte", if (movie) "300" else "150")
                }
            }
        }

        /** A plan with ads, a Premium tier or an old name ([SERVICE_ALIASES]) is the same service. */
        internal fun serviceKey(name: String, id: Int) = serviceKey(name).ifEmpty { "#$id" }

        fun serviceKey(name: String): String {
            val key = name.lowercase()
                .replace("+", " plus")
                .replace(Regex("""\b(basic|standard|premium)?\s*with ads\b"""), "")
                .replace(Regex("""[^\p{L}\p{M}\p{Nd} ]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .replace(Regex("""\s+(premium|premium plus|essential)$"""), "")
            return SERVICE_ALIASES[key] ?: key
        }

        private val SERVICE_ALIASES = mapOf("max" to "hbo max", "now tv" to "now", "apple tv plus" to "apple tv")
    }
}
