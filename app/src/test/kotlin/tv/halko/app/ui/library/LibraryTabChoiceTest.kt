// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class LibraryTabChoiceTest {
    private val all = LibraryTab(null, "All servers")
    private fun tab(server: String, id: String, title: String = id) =
        LibraryTab(Library(MediaRef(SourceId(server), id), title, MediaType.MOVIE), title)

    @Test
    fun `the chosen library stays chosen when tabs arrive before it`() {
        val before = listOf(all, tab("den", "1"), tab("den", "2"), tab("den", "films-4k"))
        val after = listOf(all, tab("loft", "a"), tab("loft", "b"), tab("den", "1"), tab("den", "2"), tab("den", "films-4k"))
        assertEquals(5, LibraryTab.selectedAfter(before, 3, after))
    }

    @Test
    fun `a renamed library is still the same tab`() {
        val before = listOf(all, tab("den", "1", "Films"))
        val after = listOf(all, tab("loft", "a"), tab("den", "1", "Movies"))
        assertEquals(2, LibraryTab.selectedAfter(before, 1, after))
    }

    @Test
    fun `All servers stays chosen`() {
        assertEquals(0, LibraryTab.selectedAfter(listOf(all, tab("den", "1")), 0, listOf(all, tab("loft", "a"), tab("den", "1"))))
    }

    @Test
    fun `a library that has gone goes back to All servers`() {
        assertEquals(0, LibraryTab.selectedAfter(listOf(all, tab("den", "1"), tab("den", "2")), 2, listOf(all, tab("den", "1"))))
    }

    @Test
    fun `the first tab list starts on All servers`() {
        assertEquals(0, LibraryTab.selectedAfter(emptyList(), 0, listOf(all, tab("den", "1"))))
    }
}
