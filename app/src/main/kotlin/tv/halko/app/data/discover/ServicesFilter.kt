// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.ServiceSort

/** Which titles every row of the Services page shows. */
enum class ServicesSort(val label: String, val sort: ServiceSort) {
    TRENDING("Trending", ServiceSort.TRENDING),
    NEW("New", ServiceSort.NEWEST),
    TOP_RATED("Top rated", ServiceSort.TOP_RATED),
}

/** Films, shows or both, mixed. */
enum class ServicesKind(val label: String, val types: List<MediaType>) {
    ALL("All", listOf(MediaType.SHOW, MediaType.MOVIE)),
    FILMS("Films", listOf(MediaType.MOVIE)),
    SHOWS("Shows", listOf(MediaType.SHOW)),
}

/**
 * The Services page's one filter for every row, kept for the device: the order, the kind of title, and whether
 * titles a server already has are left out.
 */
data class ServicesFilter(
    val sort: ServicesSort = ServicesSort.TRENDING,
    val kind: ServicesKind = ServicesKind.ALL,
    val hideOwned: Boolean = false,
) {
    /** What decides the titles asked of TMDB; hiding owned titles is done here, from the same answer. */
    val fetchKey: String get() = "${sort.name}:${kind.name}"

    /** "TRENDING,ALL,0". */
    fun encode(): String = "${sort.name},${kind.name},${if (hideOwned) 1 else 0}"

    companion object {
        /** Reads [encode]'s text; a part it doesn't know takes the default. */
        fun decode(text: String?): ServicesFilter {
            val parts = text.orEmpty().split(',')
            val default = ServicesFilter()
            return ServicesFilter(
                sort = ServicesSort.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: default.sort,
                kind = ServicesKind.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: default.kind,
                hideOwned = parts.getOrNull(2) == "1",
            )
        }
    }
}
