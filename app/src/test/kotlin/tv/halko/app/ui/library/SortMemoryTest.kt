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

class SortMemoryTest {
    @Test
    fun newLibrariesSortNewestReleaseFirstAndChoicesStick() {
        val memory = InMemorySortMemory()
        assertEquals(SortChoice(LibrarySort.YEAR), memory["MOVIE/all"])
        memory["MOVIE/all"] = SortChoice(LibrarySort.TITLE)
        assertEquals(SortChoice(LibrarySort.TITLE), memory["MOVIE/all"])
        assertEquals(SortChoice(LibrarySort.YEAR), memory["SHOW/all"])
    }

    @Test
    fun yearSortIsNewestFirstKeepingTitleOrderWithinAYear() {
        fun item(id: String, year: Int?) = MediaItem(MediaRef(SourceId("s"), id), MediaType.MOVIE, id, year = year)
        val sorted = LibraryViewModel.sortItems(listOf(item("a", 1999), item("b", 2024), item("c", null), item("d", 2024)), SortChoice(LibrarySort.YEAR))
        assertEquals(listOf("b", "d", "a", "c"), sorted.map { it.title })
    }
}
