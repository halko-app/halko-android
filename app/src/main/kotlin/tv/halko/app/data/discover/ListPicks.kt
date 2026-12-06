// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType

/** Which of the online lists' titles no server has go in Discover's "From your lists" row. */
object ListPicks {
    const val MAX_TITLES = 30
    const val MAX_LOOKUPS = 20

    /**
     * TMDB ids for [missing]: titles that have one first, in list order, then IMDb-only titles looked up through
     * [imdbToTmdb] (at most [maxLookups]). Titles with neither are left out.
     */
    suspend fun tmdbIds(
        missing: List<ListedTitle>,
        max: Int = MAX_TITLES,
        maxLookups: Int = MAX_LOOKUPS,
        imdbToTmdb: suspend (String) -> Pair<MediaType, Long>?,
    ): List<Pair<MediaType, Long>> {
        val out = LinkedHashSet<Pair<MediaType, Long>>()
        missing.forEach { t -> t.ids.tmdb?.let { if (out.size < max) out += t.type to it } }
        var lookups = 0
        for (t in missing) {
            if (out.size >= max || lookups >= maxLookups) break
            val imdb = t.ids.imdb?.takeIf { t.ids.tmdb == null } ?: continue
            lookups++
            imdbToTmdb(imdb)?.let { out += it }
        }
        return out.toList()
    }
}
