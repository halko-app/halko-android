// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import kotlin.random.Random
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Shelf

/** A genre tile on the Categories view: how many titles it has and a poster to show. */
data class Category(val genre: String, val count: Int, val poster: String?)

/**
 * Rows Halko builds itself from the catalogue, for the Recommended view when the
 * servers' own rows aren't available (the merged "All servers" view, or a server
 * without library rows).
 */
object LibraryShelves {
    const val ROW_SIZE = 30
    const val GENRE_ROWS = 6

    /** [day] picks a different "Unwatched" mix each day while keeping it stable within one. */
    fun local(items: List<MediaItem>, day: Long = System.currentTimeMillis() / DAY_MS): List<Shelf> {
        val rows = ArrayList<Shelf>()
        fun add(id: String, title: String, list: List<MediaItem>) {
            if (list.isNotEmpty()) rows += Shelf(id, title, list.take(ROW_SIZE))
        }
        add(
            "continue", "Continue watching",
            items.filter { !it.watchState.watched && it.watchState.positionMs > 0 },
        )
        add("added", "Recently added", items.filter { it.addedAtEpochMs != null }.sortedByDescending { it.addedAtEpochMs })
        add("new", "New releases", items.filter { it.year != null }.sortedByDescending { it.year })
        add("rated", "Top rated", items.filter { it.rating != null }.sortedByDescending { it.rating })
        add("unwatched", "Unwatched", items.filter { !it.watchState.watched }.shuffled(Random(day)))
        for (c in categories(items).take(GENRE_ROWS)) {
            add(
                "genre:${c.genre}", c.genre,
                items.filter { item -> item.genres.any { it.equals(c.genre, ignoreCase = true) } }
                    .sortedByDescending { it.rating ?: -1.0 },
            )
        }
        return rows
    }

    /** Genres by how many titles have them; each tile shows its best-rated title's poster. */
    fun categories(items: List<MediaItem>): List<Category> {
        val byGenre = LinkedHashMap<String, MutableList<MediaItem>>()
        val names = HashMap<String, String>()
        for (item in items) for (genre in item.genres) {
            val key = genre.trim().lowercase().takeIf { it.isNotEmpty() } ?: continue
            names.putIfAbsent(key, genre.trim())
            byGenre.getOrPut(key) { ArrayList() } += item
        }
        return byGenre.map { (key, list) ->
            Category(
                genre = names.getValue(key),
                count = list.size,
                poster = list.filter { it.artwork.poster != null }.maxByOrNull { it.rating ?: -1.0 }?.artwork?.poster,
            )
        }.sortedWith(compareByDescending<Category> { it.count }.thenBy { it.genre })
    }

    private const val DAY_MS = 24 * 60 * 60 * 1000L
}
