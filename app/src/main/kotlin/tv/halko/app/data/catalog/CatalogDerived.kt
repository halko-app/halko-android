// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.resolutionBadge
import tv.halko.app.core.model.showStatusLabel

/**
 * Values stored beside each title so filters and sorts can run in SQL. Each mirrors a rule the library screens
 * apply to a title in memory; the tests hold them together.
 */
object CatalogDerived {
    /** 1 SD, 2 HD (720p), 3 1080p, 4 1440p, 5 4K; null when the label says nothing readable. */
    fun resolutionRank(label: String?): Int? = when (resolutionBadge(label)) {
        "SD" -> 1
        "HD" -> 2
        "FHD" -> 3
        "QHD" -> 4
        "4K" -> 5
        else -> null
    }

    /** 1 still airing, 2 ended; null for anything else. */
    fun statusKind(status: String?): Int? = when (showStatusLabel(status)) {
        "Returning", "In production", "Upcoming" -> 1
        "Ended", "Cancelled" -> 2
        else -> null
    }

    /** The critics' score, as the critic sort reads it. */
    fun critic(ratings: List<Rating>): Double? = ratings.firstOrNull { it.source == Rating.Source.RT_CRITIC }?.value?.toDouble()

    /** Each genre once, as (lower-case key, name as the server wrote it), blanks left out. */
    fun genreKeys(genres: List<String>): List<Pair<String, String>> =
        genres.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.map { it.lowercase() to it }
}
