// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.cinema

import kotlin.random.Random
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType

/** Chooses which films' trailers could run before a film. */
object CinemaPicks {
    private const val ADULT = 3
    private const val UNKNOWN_FILM = 2

    /**
     * Unwatched films other than [film], best first: ones sharing a genre ahead of the rest, shuffled within each.
     * None rated for an older audience than [film]; an unrated one counts as adult.
     */
    fun candidates(film: MediaItem, all: List<MediaItem>, random: Random = Random.Default): List<MediaItem> {
        val ceiling = maturity(film.contentRating) ?: UNKNOWN_FILM
        val genres = film.genres.mapTo(HashSet()) { it.lowercase() }
        val (related, others) = all.filter {
            it.type == MediaType.MOVIE && it.ref != film.ref && !it.title.equals(film.title, ignoreCase = true) &&
                !it.watchState.watched && (maturity(it.contentRating) ?: ADULT) <= ceiling
        }.shuffled(random).partition { c -> c.genres.any { it.lowercase() in genres } }
        return related + others
    }

    /** How old an audience a rating is for, from 0 (anyone) to 3 (adults); null when it says nothing. */
    fun maturity(rating: String?): Int? {
        val r = rating?.uppercase()?.substringAfterLast('/')?.replace(" ", "")?.replace("-", "")?.replace("+", "")
            ?.takeIf { it.isNotEmpty() } ?: return null
        return when (r) {
            "G", "U", "TVY", "TVG", "TVY7", "ALL", "0", "E" -> 0
            "PG", "TVPG", "6", "7", "8", "9", "10" -> 1
            "M", "PG13", "TV14", "12", "12A", "13", "14", "15" -> 2
            "R", "MA15", "TVMA", "NC17", "R18", "X18", "16", "17", "18" -> ADULT
            else -> null
        }
    }
}
