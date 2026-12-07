// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class LibraryGridTest {
    private fun film(id: String) = MediaItem(MediaRef(SourceId("den"), id), MediaType.MOVIE, id)

    @Test
    fun `a page that overlaps the last one adds no title twice`() {
        // The server added a film between the two reads, so page 2 starts with the last title of page 1.
        val grid = LibraryGrid().withLivePage(listOf(film("a"), film("b"))).withLivePage(listOf(film("b"), film("c")))

        assertEquals(listOf("a", "b", "c"), grid.live.map { it.ref.itemId })
        assertEquals(grid.size, (0 until grid.size).map { grid.key(it) }.toSet().size)
    }

    @Test
    fun `a page that repeats a title within itself keeps the first`() {
        val grid = LibraryGrid().withLivePage(listOf(film("a"), film("b"), film("a")))

        assertEquals(listOf("a", "b"), grid.live.map { it.ref.itemId })
    }
}
