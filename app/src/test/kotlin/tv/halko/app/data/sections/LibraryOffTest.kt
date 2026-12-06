// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class LibraryOffTest {
    private fun library(place: Placement, titles: Int? = null) = PlacedLibrary(
        Library(MediaRef(SourceId("s"), "1"), "Films", MediaType.MOVIE), place, null, resolve(place, null), titles = titles,
    )

    @Test
    fun `Off is stored, named and browsed nowhere`() {
        assertEquals(Placement.Off, Placement.decode(Placement.Off.code))
        assertEquals("Off", PlaceChoices.label(library(Placement.Off)))
        assertFalse(LibraryScope.Type(MediaType.MOVIE, withSections = true).includes(library(Placement.Off)))
    }

    @Test
    fun `the line under a library says how big it is, or that it is not loaded`() {
        assertEquals("Not loaded: saves memory and loading time", PlaceChoices.detail(library(Placement.Off)))
        assertEquals("Your choice · 41,200 titles", PlaceChoices.detail(library(Placement.Hidden, titles = 41_200)))
        assertEquals("Your choice · 1 title", PlaceChoices.detail(library(Placement.Hidden, titles = 1)))
    }

    private fun profile(servers: Set<String>, off: Set<String>) = LibraryLoading.Profile(servers, off)

    @Test
    fun `a library is left unread only when every profile with its server has it off`() {
        val me = profile(setOf("a", "b"), setOf("a/1", "a/2", "b/1"))
        val other = profile(setOf("a"), setOf("a/1"))
        val loading = LibraryLoading.of(listOf(me, other), active = 0)
        assertEquals(setOf("a/1", "b/1"), loading.unread)
        assertEquals(me.off, loading.hidden)
    }
}
