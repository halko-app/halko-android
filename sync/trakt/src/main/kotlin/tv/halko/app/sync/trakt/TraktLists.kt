// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.ServiceListInfo

@Serializable
internal data class TraktTitle(val title: String? = null, val year: Int? = null, val ids: TraktIds = TraktIds())

/** A list item, or a chart row: either wraps the title under "movie"/"show", or (popular) is the title itself. */
@Serializable
internal data class TraktRow(
    val type: String? = null,
    val movie: TraktTitle? = null,
    val show: TraktTitle? = null,
    val title: String? = null,
    val year: Int? = null,
    val ids: TraktIds? = null,
)

@Serializable
internal data class TraktListIds(val trakt: Long? = null, val slug: String? = null)

@Serializable
internal data class TraktListUser(val username: String? = null, val ids: TraktListIds = TraktListIds())

@Serializable
internal data class TraktList(
    val name: String = "",
    @SerialName("item_count") val itemCount: Int? = null,
    val ids: TraktListIds = TraktListIds(),
    val user: TraktListUser? = null,
)

/**
 * Trakt's public lists and charts, read with the client ID alone; the viewer's own lists need their sign-in [token].
 * Refs are `users/{user}/lists/{slug}`, `lists/{id}`, or a chart in [CHARTS].
 */
class TraktLists(
    client: OkHttpClient,
    clientId: String,
    userAgent: String,
    private val token: (suspend () -> String)? = null,
    apiUrl: HttpUrl = "https://api.trakt.tv".toHttpUrl(),
) {
    private val http = TraktHttp(client, apiUrl, clientId, userAgent)

    suspend fun mine(): List<ServiceListInfo> {
        val auth = checkNotNull(token) { "Sign in to Trakt to see your lists." }
        return lists(http.request("GET", "users/me/lists", token = auth()).body, "me")
    }

    suspend fun ofUser(username: String): List<ServiceListInfo> {
        val user = username.trim()
        return lists(http.request("GET", "users/$user/lists").body, user)
    }

    suspend fun items(ref: String, max: Int = 500): List<ListedTitle> {
        if (CHARTS.none { it.first == ref }) return listItems(ref, max)
        val fallback = if (ref.startsWith("shows/")) MediaType.SHOW else MediaType.MOVIE
        return rows(http.request("GET", ref, mapOf("limit" to PAGE.toString())).body).mapNotNull { it.toTitle(fallback) }.take(max)
    }

    private suspend fun listItems(ref: String, max: Int): List<ListedTitle> {
        val out = ArrayList<ListedTitle>()
        // Sent when there is one, so the viewer's own private lists can be read.
        val auth = token?.invoke()
        var page = 1
        while (true) {
            val response = http.request("GET", "$ref/items", mapOf("page" to page.toString(), "limit" to PAGE.toString()), token = auth)
            out += rows(response.body).mapNotNull { it.toTitle(null) }
            if (out.size >= max || page >= (response.pageCount ?: 1)) break
            page++
        }
        return out.take(max)
    }

    private fun rows(body: String) = TraktJson.decodeFromString(ListSerializer(TraktRow.serializer()), body)

    private fun lists(body: String, user: String): List<ServiceListInfo> =
        TraktJson.decodeFromString(ListSerializer(TraktList.serializer()), body).mapNotNull { list ->
            val slug = list.ids.slug ?: list.ids.trakt?.toString() ?: return@mapNotNull null
            val owner = list.user?.ids?.slug ?: user
            ServiceListInfo("users/$owner/lists/$slug", list.name, list.user?.username, list.itemCount)
        }

    private fun TraktRow.toTitle(fallback: MediaType?): ListedTitle? {
        val (kind, t) = when {
            movie != null -> MediaType.MOVIE to movie
            show != null -> MediaType.SHOW to show
            ids != null && fallback != null -> fallback to TraktTitle(title, year, ids)
            else -> return null
        }
        val external = ExternalIds(imdb = t.ids.imdb?.takeIf { it.isNotBlank() }, tmdb = t.ids.tmdb, tvdb = t.ids.tvdb)
        if (external.isEmpty) return null
        return ListedTitle(kind, external, t.title, t.year)
    }

    companion object {
        private const val PAGE = 100

        /** Trakt's charts offered as suggestions: ref to name. */
        val CHARTS: List<Pair<String, String>> = listOf(
            "movies/trending" to "Trending films",
            "shows/trending" to "Trending shows",
            "movies/popular" to "Popular films",
            "shows/popular" to "Popular shows",
            "movies/watched/weekly" to "Most watched films this week",
            "shows/watched/weekly" to "Most watched shows this week",
            "movies/anticipated" to "Most anticipated films",
            "movies/boxoffice" to "Box office this weekend",
        )
    }
}
