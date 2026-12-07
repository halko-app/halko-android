// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlexNeighbourTest {
    private fun ep(key: String, season: Int, number: Int) =
        PlexMetadata(ratingKey = key, type = "episode", parentIndex = season, index = number)

    // The server's own order, specials last, to show the walk sorts for itself.
    private val leaves = listOf(
        ep("s1e1", 1, 1), ep("s1e2", 1, 2), ep("s2e1", 2, 1),
        ep("sp1", 0, 1), ep("sp2", 0, 2),
    )

    private fun walk(key: String, offset: Int) = PlexSource.neighbour(leaves, key, offset)?.ratingKey

    @Test
    fun theFirstEpisodeHasNoPreviousOne() {
        assertNull(walk("s1e1", -1))
    }

    @Test
    fun theWalkCrossesSeasonsButSkipsSpecials() {
        assertEquals("s1e2", walk("s1e1", 1))
        assertEquals("s2e1", walk("s1e2", 1))
        assertEquals("s1e2", walk("s2e1", -1))
        assertNull(walk("s2e1", 1))
    }

    @Test
    fun specialsStepOnlyThroughSpecials() {
        assertEquals("sp2", walk("sp1", 1))
        assertNull(walk("sp2", 1))
        assertNull(walk("sp1", -1))
    }

    @Test
    fun anEpisodeNotInTheListHasNoNeighbours() {
        assertNull(walk("other", 1))
    }
}
