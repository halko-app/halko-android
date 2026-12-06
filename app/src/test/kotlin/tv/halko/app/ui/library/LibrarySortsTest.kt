// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.MergedTitle

class LibrarySortsTest {
    private fun item(
        title: String,
        type: MediaType = MediaType.MOVIE,
        bitrate: Int? = null,
        critic: Float? = null,
        imdb: Float? = null,
        unwatched: Int? = null,
        watched: Boolean = false,
        server: String = "den",
    ) = MediaItem(
        ref = MediaRef(SourceId(server), title),
        type = type,
        title = title,
        bitrateKbps = bitrate,
        ratings = listOfNotNull(critic?.let { Rating(Rating.Source.RT_CRITIC, it) }, imdb?.let { Rating(Rating.Source.IMDB, it) }),
        unwatchedCount = unwatched,
        watchState = WatchState(watched = watched),
    )

    private fun order(items: List<MediaItem>, sort: LibrarySort, reversed: Boolean = false) =
        LibraryViewModel.sortItems(items, SortChoice(sort, reversed)).map { it.title }

    @Test
    fun `bitrate sorts highest first, unknown last either way`() {
        val items = listOf(item("A", bitrate = 4_000), item("B"), item("C", bitrate = 60_000))
        assertEquals(listOf("C", "A", "B"), order(items, LibrarySort.BITRATE))
        assertEquals(listOf("A", "C", "B"), order(items, LibrarySort.BITRATE, reversed = true))
    }

    @Test
    fun `critic score goes by the critics, not the card's other score`() {
        val items = listOf(item("A", critic = 40f, imdb = 9f), item("B", imdb = 9.5f), item("C", critic = 95f))
        assertEquals(listOf("C", "A", "B"), order(items, LibrarySort.CRITIC))
        assertEquals(listOf("A", "C", "B"), order(items, LibrarySort.CRITIC, reversed = true))
    }

    @Test
    fun `unwatched episodes, with finished shows last either way`() {
        val shows = listOf(
            item("A", MediaType.SHOW, unwatched = 3),
            item("B", MediaType.SHOW, unwatched = 9, watched = true),
            item("C", MediaType.SHOW, unwatched = 40),
        )
        assertEquals(listOf("C", "A", "B"), order(shows, LibrarySort.UNWATCHED))
        assertEquals(listOf("A", "C", "B"), order(shows, LibrarySort.UNWATCHED, reversed = true))
    }

    @Test
    fun `each new sort names its direction`() {
        fun labels(sort: LibrarySort) = SortChoice(sort).label to SortChoice(sort, reversed = true).label
        assertEquals("Highest bitrate" to "Lowest bitrate", labels(LibrarySort.BITRATE))
        assertEquals("Best reviewed" to "Worst reviewed", labels(LibrarySort.CRITIC))
        assertEquals("Most unwatched" to "Fewest unwatched", labels(LibrarySort.UNWATCHED))
    }

    @Test
    fun `a title on two servers takes the higher bitrate`() {
        val copies = listOf(item("A", server = "den"), item("A", bitrate = 30_000, server = "media box"))
        assertEquals(30_000, LibraryViewModel.combined(MergedTitle(copies.first(), copies)).bitrateKbps)
    }

    @Test
    fun `a sort is offered only where some title has its value`() {
        fun offered(vararg items: MediaItem) = LibraryUiState(facets = LibraryFacets.of(items.toList())).sorts
        assertEquals(
            listOf("A–Z", "Year", "Recently added", "Rating", "Critic score", "Runtime", "Bitrate", "Random"),
            offered(item("A", bitrate = 1, critic = 50f)).map { it.label },
        )
        assertEquals(
            listOf("A–Z", "Year", "Recently added", "Rating", "Runtime", "Unwatched episodes", "Random"),
            offered(item("S", MediaType.SHOW, unwatched = 2)).map { it.label },
        )
        // The chosen sort stays listed even when nothing has the value any more.
        assertEquals(true, LibrarySort.BITRATE in LibraryUiState(sort = SortChoice(LibrarySort.BITRATE)).sorts)
    }

    @Test
    fun `a tab browsed live offers none of the new sorts`() {
        val live = LibraryUiState(canFilter = false).sorts
        assertFalse(listOf(LibrarySort.BITRATE, LibrarySort.CRITIC, LibrarySort.UNWATCHED).any { it in live })
    }
}
