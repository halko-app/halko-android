// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef

/**
 * Every copy of a title that [CatalogManager.merge] would group with the ones already found. The merge joins copies
 * through any shared IMDb, TMDB or TVDB id, so a copy can be linked only through another copy: this keeps asking for
 * the ids it hasn't asked about until nothing new turns up.
 */
internal object IdClosure {
    /** Looks titles up by the given ids; the result may repeat what was found before. */
    fun interface Lookup {
        fun find(imdb: Set<String>, tmdb: Set<Long>, tvdb: Set<Long>): List<MediaItem>
    }

    fun widen(first: List<MediaItem>, lookup: Lookup): List<MediaItem> {
        val all = LinkedHashMap<MediaRef, MediaItem>()
        val askedImdb = HashSet<String>()
        val askedTmdb = HashSet<Long>()
        val askedTvdb = HashSet<Long>()
        var frontier = first.filter { all.putIfAbsent(it.ref, it) == null }
        while (frontier.isNotEmpty()) {
            val imdb = frontier.mapNotNullTo(HashSet()) { it.externalIds.imdb }.apply { removeAll(askedImdb) }
            val tmdb = frontier.mapNotNullTo(HashSet()) { it.externalIds.tmdb }.apply { removeAll(askedTmdb) }
            val tvdb = frontier.mapNotNullTo(HashSet()) { it.externalIds.tvdb }.apply { removeAll(askedTvdb) }
            if (imdb.isEmpty() && tmdb.isEmpty() && tvdb.isEmpty()) break
            askedImdb += imdb; askedTmdb += tmdb; askedTvdb += tvdb
            frontier = lookup.find(imdb, tmdb, tvdb).filter { all.putIfAbsent(it.ref, it) == null }
        }
        return all.values.toList()
    }
}
