// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.discover.ServiceChoice
import tv.halko.app.discover.DiscoverTitle
import androidx.compose.ui.unit.dp
import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.discover.StreamingService
import tv.halko.app.ui.theme.ServiceCardSize
import tv.halko.app.ui.tv.PosterGap
import tv.halko.app.ui.tv.RailContentStart
import tv.halko.app.ui.tv.TvSafeHorizontal
import tv.halko.app.ui.tv.posterWidthFor

class ServicesPresentationTest {
    private fun title(id: Long, type: MediaType = MediaType.MOVIE) = DiscoverTitle(id, type, "T$id", null, null, null, null, null)

    @Test
    fun titlesThatFitOnTheTvCanvas() {
        // 960 dp wide, less the collapsed rail (38 dp) and two 40 dp margins: 842 dp for the row.
        // Six posters a row: 127 dp each with 16 dp gaps; the service card is one poster wide, so five posters
        // follow it and the row ends at the right margin: 127 + 5 × (16 + 127) = 842.
        assertEquals(5, titlesThatFit(rowWidth = 842f, cardWidth = 127f, posterWidth = 127f, gap = 16f))
    }

    @Test
    fun aServiceRowHoldsOnePosterFewerThanAPosterRowAtEverySize() {
        val content = 960.dp - RailContentStart
        val row = (content - TvSafeHorizontal * 2).value
        for (perRow in PosterOverlays.PER_ROW_CHOICES) {
            val poster = posterWidthFor(content, perRow).value
            val card = poster * ServiceCardSize.widthInPosters
            val count = titlesThatFit(row, card, poster, PosterGap.value)
            assertEquals("$perRow a row", perRow - 1, count)
            // Whole posters only: the row never runs past the right margin.
            assertTrue(card + count * (poster + PosterGap.value) <= row + 0.01f)
            // "More services" cards line up with the rows above them.
            assertEquals(perRow, cardsPerLine(row, poster, PosterGap.value))
        }
    }

    @Test
    fun titlesThatFitNeverCutsAPosterInHalf() {
        // Exactly room for three: card + 3 × (poster + gap).
        assertEquals(3, titlesThatFit(rowWidth = 100f + 3 * 60f, cardWidth = 100f, posterWidth = 50f, gap = 10f))
        assertEquals(2, titlesThatFit(rowWidth = 100f + 3 * 60f - 1f, cardWidth = 100f, posterWidth = 50f, gap = 10f))
    }

    @Test
    fun titlesThatFitIsAtLeastOne() {
        assertEquals(1, titlesThatFit(rowWidth = 120f, cardWidth = 100f, posterWidth = 50f, gap = 10f))
        assertEquals(1, titlesThatFit(rowWidth = 0f, cardWidth = 100f, posterWidth = 50f, gap = 10f))
    }

    @Test
    fun hidingOwnedTitlesRefillsTheRowFromTheRest() {
        val titles = (1L..8L).map { title(it) }
        val owned = setOf(titles[0].key(), titles[2].key())
        assertEquals(listOf(1L, 2L, 3L, 4L), rowTitles(titles, owned, hideOwned = false, count = 4).map { it.tmdbId })
        assertEquals(listOf(2L, 4L, 5L, 6L), rowTitles(titles, owned, hideOwned = true, count = 4).map { it.tmdbId })
    }

    @Test
    fun aRowWithNothingLeftIsEmpty() {
        val titles = listOf(title(1), title(2))
        assertTrue(rowTitles(titles, titles.map { it.key() }.toSet(), hideOwned = true, count = 4).isEmpty())
        assertTrue(rowTitles(emptyList(), emptySet(), hideOwned = false, count = 4).isEmpty())
    }

    @Test
    fun myServicesAreTheShownOnesInOrderAndMoreServicesTheRest() {
        val s = listOf(8, 337, 9, 350).map { StreamingService(it, "S$it", null) }
        val split = splitServices(listOf(ServiceChoice(s[2], true), ServiceChoice(s[0], false), ServiceChoice(s[3], true), ServiceChoice(s[1], false)))
        assertEquals(listOf(9, 350), split.mine.map { it.id })
        assertEquals(listOf(8, 337), split.more.map { it.id })
    }

    @Test
    fun moreServicesLeavesOutShopsButNeverTheViewersOwn() {
        val netflix = StreamingService(8, "Netflix", null)
        val kids = StreamingService(175, "Netflix Kids", null)
        val shop = StreamingService(2, "Apple TV Store", null)
        val stan = StreamingService(21, "Stan", null)
        // A viewer who chose the kids version and a shop keeps them; unchosen, they aren't offered.
        val chosen = splitServices(listOf(ServiceChoice(kids, true), ServiceChoice(shop, true), ServiceChoice(netflix, false), ServiceChoice(stan, false)))
        assertEquals(listOf(175, 2), chosen.mine.map { it.id })
        assertEquals(listOf(8, 21), chosen.more.map { it.id })
        val offered = splitServices(listOf(ServiceChoice(netflix, true), ServiceChoice(kids, false), ServiceChoice(shop, false), ServiceChoice(stan, false)))
        assertEquals(listOf(21), offered.more.map { it.id })
    }

    @Test
    fun moreServicesFitsWholeCardsOnALine() {
        assertEquals(5, cardsPerLine(rowWidth = 824f, cardWidth = 150f, gap = 16f))
        assertEquals(1, cardsPerLine(rowWidth = 10f, cardWidth = 150f, gap = 16f))
    }

    @Test
    fun theSideMenuShowsServicesOnlyWithAKeyAndAChosenService() {
        assertFalse(servicesInMenu(tmdbKey = false, savedServices = null))
        // Nothing saved yet: the well-known services are chosen by default.
        assertTrue(servicesInMenu(tmdbKey = true, savedServices = null))
        assertTrue(servicesInMenu(tmdbKey = true, savedServices = "!8,9"))
        assertFalse(servicesInMenu(tmdbKey = true, savedServices = "!8,!9"))
    }

    @Test
    fun movingARowSkipsServicesWithoutOne() {
        val s = listOf(8, 337, 9, 350, 15).map { StreamingService(it, "S$it", null) }
        // 337 is hidden and 15 has its row switched off: neither has a row, and neither moves.
        val choices = listOf(ServiceChoice(s[0], true), ServiceChoice(s[1], false), ServiceChoice(s[2], true), ServiceChoice(s[4], true), ServiceChoice(s[3], true))
        val inRows = { id: Int -> id != 15 }
        val down = withRowMoved(choices, 8, 1, inRows)
        assertEquals(listOf(9, 337, 8, 15, 350), down.map { it.service.id })
        assertEquals(listOf(true, false, true, true, true), down.map { it.shown })
        assertEquals(listOf(350, 337, 8, 15, 9), withRowMoved(choices, 350, -2, inRows).map { it.service.id })
    }

    @Test
    fun movingARowStopsAtEitherEnd() {
        val s = listOf(8, 337, 9).map { StreamingService(it, "S$it", null) }
        val choices = s.map { ServiceChoice(it, true) }
        assertEquals(choices, withRowMoved(choices, 8, -1))
        assertEquals(listOf(337, 9, 8), withRowMoved(choices, 8, 5).map { it.service.id })
        assertEquals(choices, withRowMoved(choices, 999, 1))
    }
}
