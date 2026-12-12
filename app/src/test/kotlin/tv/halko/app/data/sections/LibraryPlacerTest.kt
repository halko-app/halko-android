// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryPlacerTest {
    private fun contents(titles: Int = 20, kids: Int = 0, adult: Int = 0, anime: Int = 0, sport: Int = 0, grownUp: Int = 0) =
        LibraryContents(titles, kids, adult, anime, sport, grownUp)

    @Test
    fun `names pick the section`() {
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Kids Movies", null, null))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Children's TV", null, null))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Family films", null, null))
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("ANIME", null, null))
        assertEquals(RailSection.SPORT, LibraryPlacer.suggest("Sports", null, null))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("World Cinema", null, null))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("International Films", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Adult", null, null))
    }

    @Test
    fun `animation libraries go to Kids and Indian ones to Foreign`() {
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Animations", null, null))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Animations - Movies", null, null))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Animations - Series", null, null))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("Indian", null, null))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("Indian - 4K", null, null))
    }

    @Test
    fun `an adult word anywhere in the name wins over every other section`() {
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Adult Animation", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Animations - Adult", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Indian Adult", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Kids XXX", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Hentai", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("JAV", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("NSFW", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Uncensored", null, null))
        assertNull(LibraryPlacer.suggest("Javelin", null, null))
    }

    @Test
    fun `more adult ratings and genres count`() {
        listOf("x18", "NC17", "r-18", "R 18", "R18+", "X18+", "nc-17").forEach { assert(LibraryPlacer.isAdultRating(it)) { it } }
        listOf("18", "tv-ma", "r").forEach { assert(!LibraryPlacer.isAdultRating(it)) { it } }
        listOf("Porn", "Pornography", "pornographic", "Hentai", "Erotica").forEach { assert(LibraryPlacer.isAdultGenre(it)) { it } }
    }

    @Test
    fun `names of other languages and places are Foreign, unless they are the viewer's own`() {
        fun place(name: String, viewer: String = "en") = LibraryPlacer.byName(name, viewer)
        assertEquals(RailSection.FOREIGN, place("Korean"))
        assertEquals(RailSection.FOREIGN, place("Japanese Movies"))
        assertEquals(RailSection.FOREIGN, place("K-Drama"))
        assertEquals(RailSection.FOREIGN, place("Non-English"))
        assertEquals(RailSection.FOREIGN, place("French Cinema"))
        assertEquals(RailSection.FOREIGN, place("Nordic Noir"))
        assertNull(place("French Cinema", viewer = "fr"))
        assertNull(place("English"))
        assertNull(place("British Comedy"))
        assertNull(place("Movies"))
    }

    @Test
    fun `Kids, Anime and Sport words win over a word for somewhere else`() {
        assertEquals(RailSection.ANIME, LibraryPlacer.byName("Japanese Anime", "en"))
        assertEquals(RailSection.KIDS, LibraryPlacer.byName("Indian Animations", "en"))
        assertEquals(RailSection.KIDS, LibraryPlacer.byName("French Kids", "en"))
        assertEquals(RailSection.SPORT, LibraryPlacer.byName("Spanish Sports", "en"))
        assertEquals(RailSection.ADULT, LibraryPlacer.byName("Korean Adult", "en"))
    }

    @Test
    fun `the same library name on two servers is the same name`() {
        assertEquals(LibraryPlacer.sameNameKey("Korean  Dramas"), LibraryPlacer.sameNameKey("korean dramas"))
        assertEquals(LibraryPlacer.sameNameKey("Kids'"), LibraryPlacer.sameNameKey("kids"))
    }

    @Test
    fun `whole words only`() {
        assertNull(LibraryPlacer.suggest("Skids and Spills", null, null))
        assertNull(LibraryPlacer.suggest("Movies", null, null))
    }

    @Test
    fun `an anime metadata agent picks Anime`() {
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Shows 2", "com.plexapp.agents.hama", null))
    }

    @Test
    fun `contents pick the section when most titles agree`() {
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Cartoon box", null, contents(kids = 17)))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Late", null, contents(adult = 18)))
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Series B", null, contents(anime = 16)))
        assertEquals(RailSection.SPORT, LibraryPlacer.suggest("Matches", null, contents(sport = 20)))
        assertNull(LibraryPlacer.suggest("Mixed", null, contents(kids = 10)))
    }

    @Test
    fun `too few titles say nothing`() {
        assertNull(LibraryPlacer.suggest("Tiny", null, contents(titles = 5, kids = 5)))
    }

    @Test
    fun `a plain name beats the contents`() {
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Kids", null, contents(adult = 20)))
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Anime", null, contents(kids = 20)))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Adults", null, contents(kids = 20)))
    }

    @Test
    fun `what a library holds beats a vague name`() {
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Animation", null, contents(anime = 18)))
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Japanese", null, contents(anime = 18)))
        assertEquals(RailSection.ANIME, LibraryPlacer.suggest("Japanese Shows", "com.plexapp.agents.hama", null))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("World", null, contents(kids = 18)))
        assertEquals(RailSection.SPORT, LibraryPlacer.suggest("International", null, contents(sport = 18)))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Family", null, contents(adult = 18)))
    }

    @Test
    fun `a vague name decides when the contents don't`() {
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Animation", null, contents(kids = 10, anime = 6)))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Family", null, contents(titles = 4, anime = 4)))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("Korean", null, contents(anime = 8)))
        assertEquals(PlaceReason.NAME, LibraryPlacer.explain("Korean", null, contents(anime = 8)).reason)
    }

    @Test
    fun `a vague name doesn't put grown-up titles in Kids`() {
        assertNull(LibraryPlacer.suggest("Animation", null, contents(grownUp = 10)))
        assertNull(LibraryPlacer.suggest("Family", null, contents(grownUp = 10)))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Animation", null, contents(grownUp = 9)))
        assertEquals(RailSection.KIDS, LibraryPlacer.suggest("Kids", null, contents(grownUp = 20)))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.suggest("Korean Animation", null, contents(grownUp = 10)))
    }

    @Test
    fun `young adult isn't Adults, unless another word says so`() {
        assertNull(LibraryPlacer.suggest("Young Adult", null, null))
        assertNull(LibraryPlacer.suggest("Young-Adults", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Young Adult XXX", null, null))
        assertEquals(RailSection.ADULT, LibraryPlacer.suggest("Adult, Young", null, null))
    }

    @Test
    fun `places round trip`() {
        listOf(Placement.Auto, Placement.Main, Placement.Hidden, Placement.In(RailSection.SPORT)).forEach {
            assertEquals(it, Placement.decode(it.code))
        }
        assertEquals(Placement.Auto, Placement.decode("nonsense"))
    }
}

class LibraryContentsTest {
    @Test
    fun `counts children's and adult ratings and anime and sport genres`() {
        val c = LibraryPlacer.contentsOf(listOf(
            "G" to listOf("Animation"),
            "TV-Y7" to emptyList(),
            "NC-17" to listOf("Drama"),
            null to listOf("Anime", "Action"),
            "PG-13" to listOf("Sports"),
            "R" to listOf("Erotic"),
        ))
        assertEquals(LibraryContents(titles = 6, kidsRated = 2, adultRated = 2, anime = 1, sport = 1, grownUp = 2), c)
    }

    @Test
    fun `a suggestion says what decided it`() {
        assertEquals(PlaceReason.NAME, LibraryPlacer.explain("Kids Movies", null, null).reason)
        assertEquals(PlaceReason.AGENT, LibraryPlacer.explain("Series", "com.plexapp.agents.hama", null).reason)
        assertEquals(PlaceReason.KIDS_RATINGS, LibraryPlacer.explain("Films", null, LibraryContents(10, 9, 0, 0, 0)).reason)
        assertEquals(Suggestion(null, PlaceReason.NONE), LibraryPlacer.explain("Films", null, null))
    }

    @Test
    fun `names in other scripts and accented names keep their own key`() {
        assertEquals("映画", LibraryPlacer.sameNameKey("映画"))
        assertEquals(false, LibraryPlacer.sameNameKey("映画") == LibraryPlacer.sameNameKey("アニメ"))
        assertEquals("café films", LibraryPlacer.sameNameKey("Café Films"))
        assertEquals("", LibraryPlacer.sameNameKey("!!!"))
    }

    @Test
    fun `the viewer's own language is found under its old Android code too`() {
        // A Norwegian Bokmål device reports "nb"; the name list says "no".
        assertNull(LibraryPlacer.byName("Norwegian", viewerLanguage = "nb"))
        assertEquals(RailSection.FOREIGN, LibraryPlacer.byName("Norwegian", viewerLanguage = "en"))
        // Hebrew is "iw" on older Java, Indonesian "in".
        assertNull(LibraryPlacer.byName("Hebrew", viewerLanguage = "iw"))
        assertNull(LibraryPlacer.byName("Indonesian", viewerLanguage = "in"))
    }

    @Test
    fun `a library placed by hand lends its section to libraries of the same name`() {
        assertEquals(mapOf("korean dramas" to RailSection.FOREIGN), LibraryPlacer.sameNamePlaces(listOf("Korean Dramas" to RailSection.FOREIGN)))
        // Two copies that disagree lend nothing.
        assertEquals(emptyMap<String, RailSection>(), LibraryPlacer.sameNamePlaces(listOf("Cartoons" to RailSection.KIDS, "cartoons" to RailSection.ANIME)))
    }

    @Test
    fun `Adults and Kids give a third automatic library no suggestion`() {
        val placed = listOf("Favourites" to RailSection.ADULT, "Favourites" to RailSection.KIDS)
        val automatic = LibraryPlacer.sameNameKey("favourites")
        assertNull(LibraryPlacer.sameNamePlaces(placed)[automatic])
    }

    @Test
    fun `Adults is never lent by name`() {
        assertEquals(emptyMap<String, RailSection>(), LibraryPlacer.sameNamePlaces(listOf("Late night" to RailSection.ADULT)))
    }

    @Test
    fun `plain names such as Movies and TV Shows are never lent`() {
        val plain = listOf("Movies", "TV Shows", "TV Shows 4k", "Films", "Series", "TV", "4K Movies", "Movies (UHD)", "Shows HDR", "")
        assertEquals(emptyMap<String, RailSection>(), LibraryPlacer.sameNamePlaces(plain.map { it to RailSection.ANIME }))
        // A word beyond the kind of library and its quality is enough.
        assertEquals(setOf("kids movies", "movies 2"), LibraryPlacer.sameNamePlaces(listOf("Kids Movies" to RailSection.KIDS, "Movies 2" to RailSection.KIDS)).keys)
    }
}
