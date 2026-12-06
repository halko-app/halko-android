// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType

class ListPicksTest {

    @Test
    fun fromYourListsSkipsTitlesWithoutIdsAndCapsLookups() = runTest {
        val looked = mutableListOf<String>()
        val missing = listOf(ListedTitle(MediaType.SHOW, ExternalIds(tmdb = 7)), ListedTitle(MediaType.MOVIE, ExternalIds(), "Only a name", 2001)) +
            (1..25).map { ListedTitle(MediaType.MOVIE, ExternalIds(imdb = "tt$it")) }
        val got = ListPicks.tmdbIds(missing) { imdb -> looked += imdb; MediaType.MOVIE to imdb.removePrefix("tt").toLong() + 100 }
        assertEquals(20, looked.size)
        assertEquals(MediaType.SHOW to 7L, got.first())
        assertEquals(21, got.size)
        assertEquals(MediaType.MOVIE to 101L, got[1])
    }

    @Test
    fun tmdbIdsComeFirstInListOrderAndAreCapped() = runTest {
        val missing = (1..40L).map { ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = it)) } + ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 3))
        val got = ListPicks.tmdbIds(missing) { error("no lookups needed") }
        assertEquals((1..30L).map { MediaType.MOVIE to it }, got)
    }
}
