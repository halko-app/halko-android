// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class LibraryScopeTest {
    private fun lib(id: String, type: MediaType = MediaType.MOVIE) = Library(MediaRef(SourceId("s"), id), id, type)
    private fun placed(id: String, resolved: Placement, type: MediaType = MediaType.MOVIE) =
        PlacedLibrary(lib(id, type), chosen = Placement.Auto, suggested = null, resolved = resolved)

    @Test
    fun `automatic places follow the suggestion, else Movies or TV Shows`() {
        assertEquals(Placement.In(RailSection.KIDS), resolve(Placement.Auto, RailSection.KIDS))
        assertEquals(Placement.Main, resolve(Placement.Auto, null))
        assertEquals(Placement.Hidden, resolve(Placement.Hidden, RailSection.KIDS))
        assertEquals(Placement.Main, resolve(Placement.Main, RailSection.KIDS))
    }

    @Test
    fun `a Kids library leaves Movies and a section holds films and shows`() {
        val kids = placed("k", Placement.In(RailSection.KIDS))
        val kidsShows = placed("ks", Placement.In(RailSection.KIDS), MediaType.SHOW)
        val films = placed("f", Placement.Main)
        assertFalse(LibraryScope.Type(MediaType.MOVIE).includes(kids))
        assertTrue(LibraryScope.Type(MediaType.MOVIE).includes(films))
        assertFalse(LibraryScope.Type(MediaType.SHOW).includes(films))
        assertTrue(LibraryScope.Section(RailSection.KIDS).includes(kids))
        assertTrue(LibraryScope.Section(RailSection.KIDS).includes(kidsShows))
        assertEquals(setOf(MediaType.MOVIE, MediaType.SHOW), LibraryScope.Section(RailSection.KIDS).types)
    }

    @Test
    fun `hidden libraries are in no scope`() {
        val hidden = placed("h", Placement.Hidden)
        assertFalse(LibraryScope.Type(MediaType.MOVIE).includes(hidden))
        RailSection.entries.forEach { assertFalse(LibraryScope.Section(it).includes(hidden)) }
    }

    @Test
    fun `sections show when a library is in them, unless set otherwise`() {
        val libs = listOf(placed("k", Placement.In(RailSection.KIDS)), placed("a", Placement.In(RailSection.ADULT)))
        val modes = mapOf(RailSection.SPORT to SectionMode.ALWAYS, RailSection.ADULT to SectionMode.OFF)
        assertEquals(listOf(RailSection.KIDS, RailSection.SPORT), visibleSections(libs, modes))
    }

    @Test
    fun `without side menu sections (the phone) Movies keeps section libraries but not hidden ones`() {
        val phoneMovies = LibraryScope.Type(MediaType.MOVIE, withSections = true)
        assertTrue(phoneMovies.includes(placed("k", Placement.In(RailSection.KIDS))))
        assertTrue(phoneMovies.includes(placed("f", Placement.Main)))
        assertFalse(phoneMovies.includes(placed("h", Placement.Hidden)))
        assertFalse(phoneMovies.includes(placed("ks", Placement.In(RailSection.KIDS), MediaType.SHOW)))
    }

    @Test
    fun `Home and smart lists leave out every library outside Movies and TV Shows`() {
        val libs = listOf(
            placed("f", Placement.Main),
            placed("k", Placement.In(RailSection.KIDS)),
            placed("a", Placement.In(RailSection.ADULT)),
            placed("h", Placement.Hidden),
            placed("o", Placement.Off),
        )
        assertEquals(setOf("s/k", "s/a", "s/h", "s/o"), LibrarySections.outsideMain(libs))
        assertEquals(null, LibrarySections.outsideMain(null))
    }
}
