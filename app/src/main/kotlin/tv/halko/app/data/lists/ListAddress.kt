// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What a pasted list address points at. */
sealed interface ListAddress {
    data class Found(val source: ListSource, val ref: String, val owner: String?) : ListAddress

    /** A site whose lists can only be brought in as an exported file. */
    data class ExportOnly(val source: ListSource) : ListAddress

    data object Unknown : ListAddress
}

/** Reads an MDBList, Trakt or TMDB list address; IMDb and Letterboxd addresses ask for an export instead. */
fun parseListAddress(text: String): ListAddress {
    val trimmed = text.trim()
    val url = (if ("://" in trimmed) trimmed else "https://$trimmed").toHttpUrlOrNull() ?: return ListAddress.Unknown
    val host = url.host.removePrefix("www.").removePrefix("m.")
    val path = url.pathSegments.filter { it.isNotBlank() }
    return when (host) {
        "mdblist.com" -> if (path.size >= 3 && path[0] == "lists") {
            ListAddress.Found(ListSource.MDBLIST, "${path[1]}/${path[2]}", path[1])
        } else {
            ListAddress.Unknown
        }
        "trakt.tv", "app.trakt.tv" -> when {
            path.size >= 4 && path[0] == "users" && path[2] == "lists" ->
                ListAddress.Found(ListSource.TRAKT, "users/${path[1]}/lists/${path[3]}", path[1])
            path.size >= 2 && path[0] == "lists" -> ListAddress.Found(ListSource.TRAKT, "lists/${path[1]}", null)
            else -> ListAddress.Unknown
        }
        "themoviedb.org" -> {
            val id = path.takeIf { it.size >= 2 && it[0] == "list" }?.get(1)?.substringBefore('-')?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            if (id != null) ListAddress.Found(ListSource.TMDB, "list/$id", null) else ListAddress.Unknown
        }
        "imdb.com" -> ListAddress.ExportOnly(ListSource.IMDB_FILE)
        "letterboxd.com", "boxd.it" -> ListAddress.ExportOnly(ListSource.LETTERBOXD_FILE)
        else -> ListAddress.Unknown
    }
}
