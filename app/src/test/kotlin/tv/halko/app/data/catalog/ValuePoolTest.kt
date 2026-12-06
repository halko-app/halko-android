// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import tv.halko.app.core.model.Rating

class ValuePoolTest {
    private val pool = ValuePool()

    /** A new string with the same characters, as each database row gives. */
    private fun fresh(s: String) = String(s.toCharArray())

    @Test
    fun repeatedValuesAreHeldOnce() {
        assertSame(pool.text(fresh("PG-13")), pool.text(fresh("PG-13")))
        // A server id is stored as its string, so that is what must be shared.
        assertSame(pool.source(fresh("plex-1")).value, pool.source(fresh("plex-1")).value)
        assertNull(pool.text(null))
    }

    @Test
    fun genresAndRatingsShareTheirLists() {
        val genres = pool.genres(fresh("Drama|Crime"))
        assertEquals(listOf("Drama", "Crime"), genres)
        assertSame(genres, pool.genres(fresh("Drama|Crime")))
        // A genre in another mix is the same string.
        assertSame(genres[0], pool.genres(fresh("Action|Drama"))[1])

        val ratings = pool.ratings(fresh("IMDB=7.8"))
        assertEquals(listOf(Rating(Rating.Source.IMDB, 7.8f)), ratings)
        assertSame(ratings, pool.ratings(fresh("IMDB=7.8")))
    }

    @Test
    fun nothingStoredIsAnEmptyList() {
        assertEquals(emptyList<String>(), pool.genres(null))
        assertEquals(emptyList<Rating>(), pool.ratings(null))
    }
}
