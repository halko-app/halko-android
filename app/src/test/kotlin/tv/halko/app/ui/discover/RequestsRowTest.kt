// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.RequestState
import tv.halko.app.core.model.TitleRequest
import tv.halko.app.data.discover.DiscoverRow

class RequestsRowTest {
    private val trending = DiscoverRow("Trending this week", emptyList())
    private fun request(tmdb: Long, title: String) = TitleRequest(MediaType.SHOW, tmdb, title, state = RequestState.PENDING)

    @Test
    fun `two requests for one title give one card`() {
        // Two season requests for the same show.
        val rows = withRequestsRow(listOf(trending), listOf(request(7, "Harbour Lights"), request(7, "Harbour Lights"), request(8, "Trinity")))

        assertEquals(listOf(7L, 8L), rows.first().items.map { it.tmdbId })
    }

    @Test
    fun `loading again does not add the row twice`() {
        val once = withRequestsRow(listOf(trending), listOf(request(7, "Harbour Lights")))
        val twice = withRequestsRow(once, listOf(request(7, "Harbour Lights")))

        assertEquals(listOf("Your requests", "Trending this week"), twice.map { it.title })
    }

    @Test
    fun `only requests still on their way get a card`() {
        val states = RequestState.entries.map { TitleRequest(MediaType.MOVIE, it.ordinal.toLong(), it.name, state = it) }
        val row = withRequestsRow(listOf(trending), states).first()
        assertEquals(listOf("PENDING", "APPROVED", "PROCESSING", "PARTLY_AVAILABLE"), row.items.map { it.title })
    }

    @Test
    fun `no requests leaves the rows alone`() {
        assertEquals(listOf(trending), withRequestsRow(listOf(trending), emptyList()))
    }
}
