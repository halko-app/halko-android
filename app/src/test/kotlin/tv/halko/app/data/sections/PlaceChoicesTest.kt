// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class PlaceChoicesTest {
    private fun placed(chosen: Placement, suggested: RailSection?, type: MediaType = MediaType.MOVIE) =
        PlacedLibrary(Library(MediaRef(SourceId("s"), "1"), "Cartoons", type), chosen, suggested, resolve(chosen, suggested))

    @Test
    fun `labels say where a library goes`() {
        assertEquals("Kids", PlaceChoices.label(placed(Placement.Auto, RailSection.KIDS)))
        assertEquals("TV Shows", PlaceChoices.label(placed(Placement.Auto, null, MediaType.SHOW)))
        assertEquals("Movies", PlaceChoices.label(placed(Placement.Main, RailSection.KIDS)))
        assertEquals("Anime", PlaceChoices.label(placed(Placement.In(RailSection.ANIME), null)))
        assertEquals("Hidden", PlaceChoices.label(placed(Placement.Hidden, null)))
    }

    @Test
    fun `the line under a library says why it is there`() {
        fun auto(reason: PlaceReason, section: RailSection?) =
            PlacedLibrary(Library(MediaRef(SourceId("s"), "1"), "Sports", MediaType.MOVIE), Placement.Auto, section, resolve(Placement.Auto, section), reason)
        assertEquals("Automatic: from the library's name", PlaceChoices.detail(auto(PlaceReason.NAME, RailSection.SPORT)))
        assertEquals("Automatic: most titles have children's age ratings", PlaceChoices.detail(auto(PlaceReason.KIDS_RATINGS, RailSection.KIDS)))
        assertEquals("Automatic: no sign it belongs in a section", PlaceChoices.detail(auto(PlaceReason.NONE, null)))
        assertEquals("Your choice", PlaceChoices.detail(placed(Placement.Hidden, null)))
    }

    @Test
    fun `OK steps through every place and back to Automatic`() {
        val seen = generateSequence(Placement.Auto as Placement) { PlaceChoices.next(it) }.take(10).toList()
        assertEquals(
            listOf(Placement.Auto, Placement.Main) + RailSection.entries.map { Placement.In(it) } + Placement.Hidden + Placement.Off,
            seen.take(9),
        )
        assertEquals(Placement.Auto, seen[9])
    }

    @Test
    fun `new libraries are the ones not reviewed yet`() {
        val libs = listOf(placed(Placement.Auto, null))
        assertEquals(listOf("s/1"), PlaceChoices.unseen(libs, emptySet()).map { it.key })
        assertEquals(emptyList<String>(), PlaceChoices.unseen(libs, setOf("s/1")).map { it.key })
    }

    @Test
    fun `a choice list names Automatic with where it would put the library`() {
        val lib = placed(Placement.Hidden, RailSection.SPORT)
        assertEquals("Automatic · Sports", PlaceChoices.choiceName(Placement.Auto, lib))
        assertEquals("Movies", PlaceChoices.choiceName(Placement.Main, lib))
    }

    @Test
    fun `a section's line says whether it shows and why`() {
        val sport = PlacedLibrary(Library(MediaRef(SourceId("s"), "1"), "Sports", MediaType.SHOW), Placement.Auto, RailSection.SPORT, Placement.In(RailSection.SPORT))
        assertEquals("Showing: 1 library (Sports)", PlaceChoices.sectionDetail(RailSection.SPORT, SectionMode.AUTO, listOf(sport)))
        assertEquals("Hidden until a library is placed here", PlaceChoices.sectionDetail(RailSection.KIDS, SectionMode.AUTO, listOf(sport)))
        assertEquals("Always in the side menu", PlaceChoices.sectionDetail(RailSection.KIDS, SectionMode.ALWAYS, emptyList()))
        assertEquals("Never in the side menu; its libraries stay out of Movies and TV Shows", PlaceChoices.sectionDetail(RailSection.SPORT, SectionMode.OFF, listOf(sport)))
        assertEquals(SectionMode.ALWAYS, PlaceChoices.nextMode(SectionMode.AUTO))
        assertEquals(SectionMode.AUTO, PlaceChoices.nextMode(SectionMode.OFF))
    }

    @Test
    fun `the review opens from Home once there are libraries not reviewed yet`() {
        val libs = listOf(placed(Placement.Auto, null))
        assertEquals(true, PlaceChoices.reviewDue(libs, emptySet(), onHome = true))
        assertEquals(false, PlaceChoices.reviewDue(libs, setOf("s/1"), onHome = true))
        assertEquals(false, PlaceChoices.reviewDue(libs, emptySet(), onHome = false))
        // Still loading: wait rather than open on a guess.
        assertEquals(false, PlaceChoices.reviewDue(null, emptySet(), onHome = true))
        assertEquals(false, PlaceChoices.reviewDue(libs, null, onHome = true))
        assertEquals(false, PlaceChoices.reviewDue(emptyList(), emptySet(), onHome = true))
    }

    @Test
    fun `side menu section names are plurals where the word has one`() {
        assertEquals(listOf("Kids", "Anime", "Sports", "Foreign", "Adults"), RailSection.entries.map { it.label })
        // Saved choices go by code, which hasn't changed.
        assertEquals(listOf("kids", "anime", "sport", "foreign", "adult"), RailSection.entries.map { it.code })
    }

}
