// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

@Serializable
enum class ListSource(val label: String) {
    MDBLIST("MDBList"),
    TRAKT("Trakt"),
    TMDB("TMDB"),
    IMDB_FILE("IMDb export"),
    LETTERBOXD_FILE("Letterboxd export"),
    ;

    /** Uploads are kept as they are; the others are read again from the service. */
    val isUpload: Boolean get() = this == IMDB_FILE || this == LETTERBOXD_FILE
}

/** How a list was added: a suggestion, the viewer's own, another user's, an address or an upload. */
@Serializable
enum class ListOrigin { SUGGESTED, OWN, USER, ADDRESS, UPLOAD }

/** A list the viewer has switched on, shown as a Home row of the titles their servers have. */
@Serializable
data class OnlineList(
    val id: String,
    val name: String,
    val source: ListSource,
    /** The service's own path or id for the list (see [ListAddress]); an upload's is its id. */
    val ref: String,
    val origin: ListOrigin,
    val owner: String? = null,
) {
    /** Letterboxd exports carry no ids, so their titles are matched by name and year. */
    val byTitle: Boolean get() = source == ListSource.LETTERBOXD_FILE

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun encode(lists: List<OnlineList>): String = json.encodeToString(ListSerializer(serializer()), lists)

        fun decode(value: String?): List<OnlineList> {
            if (value == null) return emptyList()
            val entries = runCatching { json.parseToJsonElement(value) }.getOrNull() as? JsonArray ?: return emptyList()
            return entries.mapNotNull { runCatching { json.decodeFromJsonElement(serializer(), it) }.getOrNull() }
        }
    }
}
