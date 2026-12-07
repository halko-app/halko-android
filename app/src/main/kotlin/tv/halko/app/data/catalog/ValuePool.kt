// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId

/**
 * One copy of each value that repeats down a catalogue read (server, age rating, picture, genres, scores). Every
 * database row gives new strings; across tens of thousands of titles that is most of what they weigh. A pool lives
 * for one read and goes with its result; a pass over the whole catalogue takes a new one for each page, so what it
 * holds doesn't grow with the library.
 */
class ValuePool {
    private val texts = HashMap<String, String>()
    private val sources = HashMap<String, SourceId>()
    private val genreLists = HashMap<String, List<String>>()
    private val ratingLists = HashMap<String, List<Rating>>()

    fun text(value: String?): String? = value?.let { texts.getOrPut(it) { it } }

    fun source(value: String): SourceId = sources.getOrPut(value) { SourceId(value) }

    fun genres(raw: String?): List<String> =
        if (raw == null) emptyList() else genreLists.getOrPut(raw) { CatalogStore.decodeGenres(raw).map { text(it)!! } }

    fun ratings(raw: String?): List<Rating> =
        if (raw == null) emptyList() else ratingLists.getOrPut(raw) { CatalogStore.decodeRatings(raw) }
}
