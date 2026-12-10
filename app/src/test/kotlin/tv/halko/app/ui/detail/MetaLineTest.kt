// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.RatingBoard
import tv.halko.app.core.model.SourceId

/** The line under a title's name shows its rating as it is properly written, and nothing for "not rated". */
class MetaLineTest {
    private fun film(rated: String?) = MediaItem(
        ref = MediaRef(SourceId("den"), "f"),
        type = MediaType.MOVIE,
        title = "Film",
        year = 2019,
        contentRating = rated,
    )

    @Test
    fun `a rating is written the way its board writes it`() {
        assertEquals(listOf("2019", "MA 15+"), film("au/MA15+").metaFacts().map { it.text })
    }

    @Test
    fun `not rated shows no rating`() {
        assertEquals(listOf("2019"), film("Not Rated").metaFacts().map { it.text })
        assertEquals(listOf("2019"), film(null).metaFacts().map { it.text })
    }

    @Test
    fun `only the rating is drawn as a rating`() {
        val facts = film("gb/15").copy(runtimeMs = 90 * 60_000L).metaFacts()
        assertEquals(listOf("2019", "15", "1h 30m"), facts.map { it.text })
        assertEquals(listOf(false, true, false), facts.map { it is TitleFact.Rated })
    }

    @Test
    fun `a shared rating is read as the board of the viewer's country`() {
        fun board(country: String) = film("PG").metaFacts(country).filterIsInstance<TitleFact.Rated>().single().rating.board
        assertEquals(RatingBoard.ACB, board("AU"))
        assertEquals(RatingBoard.BBFC, board("GB"))
        assertEquals(RatingBoard.MPA, board("US"))
    }

    @Test
    fun `a screen reader hears the facts as one line`() {
        assertEquals("2019, rated MA 15+, 1h 30m", titleFactsDescription(film("au/MA15+").copy(runtimeMs = 90 * 60_000L).metaFacts()))
        assertEquals("2019", titleFactsDescription(film(null).metaFacts()))
    }
}
