// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgeRatingTest {
    private fun read(raw: String?, country: String? = null) = AgeRatings.read(raw, country)
    private fun rated(board: RatingBoard, label: String) = AgeRating(board, label)

    @Test fun `nothing is read from no rating`() {
        for (raw in listOf(null, "", "  ", "Not Rated", "NR", "Unrated", "unrated", "Approved", "Passed", "au/Revoked", "N/A")) {
            assertNull("'$raw'", read(raw))
        }
    }

    @Test fun `Australian ratings are written as the board writes them`() {
        val expected = mapOf(
            "au/G" to "G", "au/PG" to "PG", "au/M" to "M", "au/M15+" to "M",
            "au/MA15+" to "MA 15+", "au/MA 15+" to "MA 15+", "au/MA" to "MA 15+", "au/MA-15" to "MA 15+",
            "au/R 18+" to "R 18+", "au/R18+" to "R 18+", "au/R" to "R 18+", "au/18+" to "R 18+",
            "au/X18+" to "X 18+", "au/X 18+" to "X 18+", "au/X" to "X 18+",
            "AU-M" to "M", "AU-PG" to "PG", "AU-MA 15+" to "MA 15+",
            "MA 15+" to "MA 15+", "MA15+" to "MA 15+", "R 18+" to "R 18+", "R18+" to "R 18+", "M" to "M",
        )
        for ((raw, label) in expected) assertEquals(raw, rated(RatingBoard.ACB, label), read(raw))
    }

    @Test fun `American ratings keep film and television apart`() {
        assertEquals(rated(RatingBoard.MPA, "PG-13"), read("PG-13"))
        assertEquals(rated(RatingBoard.MPA, "NC-17"), read("NC-17"))
        assertEquals(rated(RatingBoard.MPA, "R"), read("R"))
        assertEquals(rated(RatingBoard.US_TV, "TV-MA"), read("TV-MA"))
        assertEquals(rated(RatingBoard.US_TV, "TV-14"), read("TV-14"))
        assertEquals(rated(RatingBoard.US_TV, "TV-Y7"), read("TV-Y7"))
        assertEquals(rated(RatingBoard.US_TV, "TV-Y7"), read("TV-Y7-FV"))
        assertEquals(rated(RatingBoard.US_TV, "TV-PG"), read("us/TV-PG"))
        assertEquals(rated(RatingBoard.MPA, "PG-13"), read("us/PG-13"))
    }

    @Test fun `British ratings`() {
        assertEquals(rated(RatingBoard.BBFC, "15"), read("gb/15"))
        assertEquals(rated(RatingBoard.BBFC, "12A"), read("12A"))
        assertEquals(rated(RatingBoard.BBFC, "15"), read("15"))
        assertEquals(rated(RatingBoard.BBFC, "U"), read("U"))
        assertEquals(rated(RatingBoard.BBFC, "R18"), read("R18"))
        assertEquals(rated(RatingBoard.BBFC, "18"), read("uk/18"))
    }

    @Test fun `a rating shared by several boards follows the viewer's country`() {
        assertEquals(rated(RatingBoard.ACB, "PG"), read("PG", "AU"))
        assertEquals(rated(RatingBoard.BBFC, "PG"), read("PG", "GB"))
        assertEquals(rated(RatingBoard.MPA, "PG"), read("PG", "US"))
        assertEquals(rated(RatingBoard.MPA, "PG"), read("PG"))
        assertEquals(rated(RatingBoard.ACB, "G"), read("G", "AU"))
        // The British board has no G, so a bare G in Britain is read as the first board that has it.
        assertEquals(rated(RatingBoard.MPA, "G"), read("G", "GB"))
    }

    @Test fun `a level the viewer's board lacks is read as the board that has it`() {
        // Australia has no plain R: a bare R is the American one. A country on the rating itself wins.
        assertEquals(rated(RatingBoard.MPA, "R"), read("R", "AU"))
        assertEquals(rated(RatingBoard.ACB, "R 18+"), read("au/R", "US"))
        // M exists only in Australia, so it is read that way whatever the country.
        assertEquals(rated(RatingBoard.ACB, "M"), read("M", "US"))
    }

    @Test fun `ratings from other boards are shown as tidy text`() {
        assertEquals(rated(RatingBoard.OTHER, "FSK 16"), read("DE-16"))
        assertEquals(rated(RatingBoard.OTHER, "16+"), read("-16"))
        assertEquals(rated(RatingBoard.OTHER, "16+"), read("+16"))
        assertEquals(rated(RatingBoard.OTHER, "16+"), read("16+"))
        assertEquals(rated(RatingBoard.OTHER, "13+"), read("au/13+"))
        assertEquals(rated(RatingBoard.OTHER, "SOA"), read("au/SOA"))
        assertEquals(rated(RatingBoard.OTHER, "NC16"), read("NC16"))
        assertEquals(rated(RatingBoard.OTHER, "16"), read("16"))
        assertEquals(rated(RatingBoard.OTHER, "FR 12"), read("fr/12"))
    }

    @Test fun `case and spacing do not matter`() {
        assertEquals(read("au/MA15+"), read("AU/ma 15+"))
        assertEquals(read("TV-MA"), read("tv-ma"))
        assertEquals(read("PG-13"), read(" pg-13 "))
    }

    @Test fun `every string the test libraries held reads without failing`() {
        // The ratings found in a real set of libraries (strings only).
        val seen = listOf(
            "au/M", "au/PG", "Not Rated", "au/MA15+", "au/MA 15+", "TV-MA", "R", "TV-14", "au/G", "M", "PG", "PG-13", "TV-PG",
            "MA 15+", "G", "TV-G", "au/R 18+", "NR", "au/R18+", "au/R", "TV-Y7", "au/MA", "MA15+", "TV-Y", "au/A", "R 18+",
            "au/SOA", "Approved", "NC-17", "au/NRC", "Passed", "15", "16", "au/E", "au/18+", "12", "16+", "au/13+", "-16",
            "TV-Y7-FV", "R18+", "13+", "au/RC", "au/16+", "AU-M", "au/M15+", "18+", "au/7+", "AU-MA 15+", "18", "12+", "NC16",
            "14", "-12", "U", "AU-PG", "+16", "RC", "M18", "GP", "19", "12A", "au/U18+", "au/Revoked", "R21", "14A", "au/MA-15",
            "X", "TV-13", "AP", "18A", "au/X18+", "au/X 18+", "au/X", "L", "E10+", "AA", "au/P", "au/G8+", "Unrated", "U/A 13+",
            "TP", "T", "MA-17", "MA-13", "M/PG", "K-16", "F", "E", "A", "17+", "15A", "15+", "14+", "+18",
        )
        for (raw in seen) read(raw, "AU")
        // Nothing a server sends becomes an empty badge.
        for (raw in seen) read(raw, "AU")?.let { assertFalse("'$raw'", it.label.isBlank()) }
    }

    @Test fun `maturity keeps the answers the cinema picks gave`() {
        assertEquals(0, AgeRatings.maturity("G"))
        assertEquals(0, AgeRatings.maturity("TV-Y7"))
        assertEquals(1, AgeRatings.maturity("au/PG"))
        assertEquals(2, AgeRatings.maturity("PG-13"))
        assertEquals(2, AgeRatings.maturity("M"))
        for (rating in listOf("au/MA15+", "AU-MA 15+", "au/MA", "MA 15+", "TV-MA", "de/16")) {
            assertEquals(rating, 3, AgeRatings.maturity(rating))
        }
        assertEquals(0, AgeRatings.maturity("au/P"))
        assertEquals(0, AgeRatings.maturity("au/C"))
        assertEquals(0, AgeRatings.maturity("TV-Y7-FV"))
        assertEquals(3, AgeRatings.maturity("R"))
        assertNull(AgeRatings.maturity("Not Rated"))
        assertNull(AgeRatings.maturity(null))
    }

    @Test fun `kids and adult checks keep their old answers`() {
        assertTrue(AgeRatings.isKids("au/G"))
        assertTrue(AgeRatings.isKids("TV-Y7"))
        assertTrue(AgeRatings.isKids("us/PG"))
        assertFalse(AgeRatings.isKids("M"))
        assertFalse(AgeRatings.isKids(null))
        assertTrue(AgeRatings.isAdult("NC-17"))
        assertTrue(AgeRatings.isAdult("au/X18+"))
        assertTrue(AgeRatings.isAdult("R18+"))
        assertFalse(AgeRatings.isAdult("R"))
        assertFalse(AgeRatings.isAdult("MA 15+"))
    }

    @Test fun `a filter groups the same rating written different ways`() {
        assertEquals("MA 15+", AgeRatings.facet("au/MA15+"))
        assertEquals(AgeRatings.facet("au/MA15+"), AgeRatings.facet("MA 15+"))
        assertEquals(AgeRatings.facet("us/PG-13"), AgeRatings.facet("PG-13"))
        assertNull(AgeRatings.facet("Not Rated"))
    }

    @Test fun `spaced adult labels and bare signs are handled`() {
        assertTrue(AgeRatings.isAdult("R 18+"))
        assertTrue(AgeRatings.isAdult("X 18+"))
        assertNull(AgeRatings.read("+"))
        assertNull(AgeRatings.facet("-"))
    }

    @Test
    fun `a dash-prefixed age from another country keeps its band`() {
        assertEquals(3, AgeRatings.maturity("DE-16"))
        assertEquals(3, AgeRatings.maturity("fr-18"))
        assertEquals(3, AgeRatings.maturity("de/16"))
    }
}
