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
import tv.halko.app.discover.StreamingService

class ServicesPresentationTest {
    private fun title(id: Long, type: MediaType = MediaType.MOVIE) = DiscoverTitle(id, type, "T$id", null, null, null, null, null)

    @Test
    fun titlesThatFitOnTheTvCanvas() {
        // 960 dp wide, less the rail (about 56 dp) and two 40 dp margins: 824 dp for the row.
        // Six posters a row: 124 dp each with 16 dp gaps; the service card is 1.3 posters wide.
        assertEquals(4, titlesThatFit(rowWidth = 824f, cardWidth = 161f, posterWidth = 124f, gap = 16f))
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
}
