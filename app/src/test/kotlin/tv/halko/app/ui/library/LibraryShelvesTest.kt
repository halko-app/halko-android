// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class LibraryShelvesTest {

    private fun item(
        title: String,
        year: Int? = null,
        genres: List<String> = emptyList(),
        rating: Double? = null,
        watched: Boolean = false,
        position: Long = 0,
        added: Long? = null,
    ) = MediaItem(
        ref = MediaRef(SourceId("a"), title),
        type = MediaType.MOVIE,
        title = title,
        year = year,
        genres = genres,
        rating = rating,
        watchState = WatchState(watched = watched, positionMs = position),
        addedAtEpochMs = added,
        artwork = Artwork(poster = "p/$title"),
    )

    @Test
    fun `rows appear only when they have titles`() {
        val rows = LibraryShelves.local(listOf(item("A", watched = true)))
        assertEquals(listOf<String>(), rows.map { it.id })
    }

    @Test
    fun `continue watching holds started unwatched titles`() {
        val rows = LibraryShelves.local(listOf(item("A", position = 10), item("B", position = 10, watched = true), item("C")))
        assertEquals(listOf("A"), rows.first { it.id == "continue" }.items.map { it.title })
    }

    @Test
    fun `recently added and top rated are ordered`() {
        val items = listOf(item("Old", added = 1, rating = 9.0), item("New", added = 5, rating = 6.0), item("Mid", added = 3))
        val rows = LibraryShelves.local(items).associateBy { it.id }
        assertEquals(listOf("New", "Mid", "Old"), rows.getValue("added").items.map { it.title })
        assertEquals(listOf("Old", "New"), rows.getValue("rated").items.map { it.title })
    }

    @Test
    fun `unwatched mix is stable within a day and skips watched titles`() {
        val items = (1..50).map { item("T$it", watched = it % 5 == 0) }
        val a = LibraryShelves.local(items, day = 7).first { it.id == "unwatched" }.items
        val b = LibraryShelves.local(items, day = 7).first { it.id == "unwatched" }.items
        assertEquals(a, b)
        assertFalse(a.any { it.watchState.watched })
        assertEquals(LibraryShelves.ROW_SIZE, a.size)
    }

    @Test
    fun `categories merge case and are ordered by size`() {
        val items = listOf(
            item("A", genres = listOf("Drama"), rating = 5.0),
            item("B", genres = listOf("drama", "Comedy"), rating = 8.0),
            item("C", genres = listOf("Action")),
        )
        val cats = LibraryShelves.categories(items)
        assertEquals(listOf("Drama", "Action", "Comedy"), cats.map { it.genre })
        assertEquals(2, cats.first().count)
        assertEquals("p/B", cats.first().poster)
    }

    @Test
    fun `genre rows follow the biggest categories`() {
        val items = listOf(item("A", genres = listOf("Drama")), item("B", genres = listOf("Drama")), item("C", genres = listOf("Horror")))
        val ids = LibraryShelves.local(items).map { it.id }
        assertTrue(ids.indexOf("genre:Drama") < ids.indexOf("genre:Horror"))
    }
}
