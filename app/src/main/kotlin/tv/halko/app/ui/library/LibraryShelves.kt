// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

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
        val picker = Picker(categories(items).take(GENRE_ROWS).map { it.genre }, day)
        items.forEach(picker::offer)
        return picker.rows()
    }

    /**
     * Builds the rows from titles offered one at a time, holding only each row's best so far, so a library of any size
     * takes one pass. [genres] are the genre rows wanted, biggest first.
     */
    class Picker(private val genres: List<String>, private val day: Long = System.currentTimeMillis() / DAY_MS) {
        private val byTitle = compareBy<Offered> { it.sortTitle }
        private val continuing = Best(byTitle)
        private val added = Best(compareByDescending<Offered> { it.item.addedAtEpochMs }.then(byTitle))
        private val released = Best(compareByDescending<Offered> { it.item.year }.then(byTitle))
        private val rated = Best(compareByDescending<Offered> { it.item.rating }.then(byTitle))
        private val unwatched = Best(compareBy<Offered> { it.mix })
        private val byGenre = genres.map { it to Best(compareByDescending<Offered> { o -> o.item.rating ?: -1.0 }.then(byTitle)) }

        fun offer(item: MediaItem) {
            val o = Offered(item, tv.halko.app.data.catalog.CatalogStore.sortTitle(item.title), mix("${item.ref.source.value}/${item.ref.itemId}"))
            val w = item.watchState
            if (!w.watched && w.positionMs > 0) continuing.offer(o)
            if (item.addedAtEpochMs != null) added.offer(o)
            if (item.year != null) released.offer(o)
            if (item.rating != null) rated.offer(o)
            if (!w.watched) unwatched.offer(o)
            for ((genre, best) in byGenre) if (item.genres.any { it.equals(genre, ignoreCase = true) }) best.offer(o)
        }

        fun rows(): List<Shelf> = buildList {
            fun add(id: String, title: String, best: Best) = best.sorted().takeIf { it.isNotEmpty() }?.let { add(Shelf(id, title, it)) }
            add("continue", "Continue watching", continuing)
            add("added", "Recently added", added)
            add("new", "New releases", released)
            add("rated", "Top rated", rated)
            add("unwatched", "Unwatched", unwatched)
            for ((genre, best) in byGenre) add("genre:$genre", genre, best)
        }

        /** The same title's place in the mix all day, whatever else is in the library; a new one the next day. */
        private fun mix(key: String): Long {
            var z = key.hashCode().toLong() * -0x61c8864680b583ebL + day
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
    }

    /** A title offered to the rows, with what they sort it by worked out once. */
    private class Offered(val item: MediaItem, val sortTitle: String, val mix: Long)

    /** The first [ROW_SIZE] of what is offered, in [order]. */
    private class Best(private val order: Comparator<Offered>) {
        private val heap = java.util.PriorityQueue(ROW_SIZE + 1, order.reversed())

        fun offer(o: Offered) {
            // Most titles don't make a full row: one comparison turns them away.
            if (heap.size == ROW_SIZE && order.compare(o, heap.peek()) >= 0) return
            heap.add(o)
            if (heap.size > ROW_SIZE) heap.poll()
        }

        fun sorted(): List<MediaItem> = heap.sortedWith(order).map { it.item }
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
