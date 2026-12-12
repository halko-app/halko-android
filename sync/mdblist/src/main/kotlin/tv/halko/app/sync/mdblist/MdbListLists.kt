// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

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
import tv.halko.app.sync.mdblist.MdbListSyncService.Companion.toExternal

@Serializable
internal data class MdbListInfo(
    val id: Long = 0,
    val name: String = "",
    val slug: String? = null,
    @SerialName("user_name") val userName: String? = null,
    val items: Int? = null,
)

@Serializable
internal data class MdbListItem(
    val title: String? = null,
    @SerialName("release_year") val releaseYear: Int? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
    @SerialName("tvdb_id") val tvdbId: Long? = null,
    val ids: MdbIds? = null,
)

@Serializable
internal data class MdbListPage(
    val movies: List<MdbListItem> = emptyList(),
    val shows: List<MdbListItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    val pagination: MdbPagination? = null,
)

/**
 * MDBList's lists, read with the viewer's API key: its own charts, the most liked lists, the viewer's lists, anyone's
 * public lists, and a list's titles. Refs are `official/{slug}`, `id/{id}` or `{user}/{slug}`.
 */
class MdbListLists(
    client: OkHttpClient,
    apiKey: String,
    baseUrl: HttpUrl = "https://api.mdblist.com".toHttpUrl(),
) {
    private val http = MdbListHttp(client, apiKey, baseUrl)

    suspend fun official(): List<ServiceListInfo> =
        infos(http.request("GET", "lists/official")).map { ServiceListInfo("official/${it.slug ?: it.id}", it.name, null, it.items) }

    suspend fun top(limit: Int = 10): List<ServiceListInfo> =
        infos(http.request("GET", "lists/top", mapOf("limit" to limit.toString()))).map { ServiceListInfo("id/${it.id}", it.name, it.userName, it.items) }

    suspend fun mine(): List<ServiceListInfo> = infos(http.request("GET", "lists/user")).map { it.toInfo(null) }

    suspend fun ofUser(username: String): List<ServiceListInfo> =
        infos(http.request("GET", "lists/user/${username.trim()}")).map { it.toInfo(username.trim()) }

    suspend fun items(ref: String, max: Int = 500): List<ListedTitle> {
        val path = when {
            ref.startsWith("official/") -> "lists/$ref/items"
            ref.startsWith("id/") -> "lists/${ref.removePrefix("id/")}/items"
            else -> "lists/$ref/items"
        }
        val out = ArrayList<ListedTitle>()
        var cursor: String? = null
        val asked = HashSet<String>()
        var pages = 0
        do {
            val params = buildMap {
                put("limit", minOf(PAGE, max).toString())
                cursor?.let { put("cursor", it) }
            }
            val page = MdbJson.decodeFromString(MdbListPage.serializer(), http.request("GET", path, params))
            val titles = page.movies.map { it.toTitle(MediaType.MOVIE) } + page.shows.map { it.toTitle(MediaType.SHOW) }
            out += titles
            // An empty page, a cursor already followed or too many pages ends the list rather than asking for ever.
            cursor = (page.nextCursor ?: page.pagination?.nextCursor)?.takeIf { titles.isNotEmpty() && asked.add(it) }
        } while (cursor != null && out.size < max && ++pages < MAX_PAGES)
        return out.take(max)
    }

    private fun infos(body: String) = MdbJson.decodeFromString(ListSerializer(MdbListInfo.serializer()), body)

    private fun MdbListInfo.toInfo(fallbackUser: String?): ServiceListInfo {
        val user = userName ?: fallbackUser
        val ref = if (user != null && slug != null) "$user/$slug" else "id/$id"
        return ServiceListInfo(ref, name, userName, items)
    }

    private fun MdbListItem.toTitle(type: MediaType): ListedTitle {
        val external = ids?.toExternal() ?: ExternalIds()
        return ListedTitle(
            type,
            ExternalIds(
                imdb = external.imdb ?: imdbId?.takeIf { it.isNotBlank() },
                tmdb = external.tmdb,
                tvdb = external.tvdb ?: tvdbId?.takeIf { it > 0 },
            ),
            title,
            releaseYear,
        )
    }

    private companion object {
        const val PAGE = 500
        const val MAX_PAGES = 50
    }
}
