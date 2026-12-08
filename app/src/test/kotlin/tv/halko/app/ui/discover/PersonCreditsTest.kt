// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.BoxOffice
import tv.halko.app.discover.DiscoverTitle

class PersonCreditsTest {
    private val today = "2026-12-08"

    private fun t(id: Long, released: String?, popularity: Double = 1.0, rating: Double? = null, type: MediaType = MediaType.MOVIE) =
        DiscoverTitle(id, type, "T$id", released?.take(4)?.toIntOrNull(), null, null, null, rating, released, popularity)

    private val credits = listOf(
        t(1, "1999-03-31", popularity = 50.0, rating = 8.7),
        t(2, "2010-07-16", popularity = 90.0, rating = 8.4),
        t(3, "2027-05-14", popularity = 5.0),
        t(4, null, popularity = 2.0),
        t(5, "2005-01-01", popularity = 10.0, type = MediaType.SHOW),
        t(6, "2026-12-25", popularity = 1.0),
    )

    @Test
    fun `upcoming is what comes after today, soonest first`() {
        assertEquals(listOf(6L, 3L), PersonCredits.upcoming(credits, today).map { it.tmdbId })
    }

    @Test
    fun `the other sorts leave upcoming work out and put unknowns last`() {
        fun ids(sort: CreditSort, money: Map<Long, BoxOffice> = emptyMap()) = PersonCredits.sorted(credits, sort, money, today).map { it.tmdbId }
        assertEquals(listOf(2L, 1L, 5L, 4L), ids(CreditSort.POPULAR))
        assertEquals(listOf(2L, 5L, 1L, 4L), ids(CreditSort.NEWEST))
        assertEquals(listOf(1L, 5L, 2L, 4L), ids(CreditSort.OLDEST))
        assertEquals(listOf(1L, 2L, 5L, 4L), ids(CreditSort.RATING))
        val money = mapOf(1L to BoxOffice(463_000_000, 63_000_000), 2L to BoxOffice(836_000_000, 160_000_000), 5L to BoxOffice(999_000_000_000, 1))
        assertEquals(listOf(2L, 1L, 5L, 4L), ids(CreditSort.BOX_OFFICE, money))
        assertEquals(listOf(2L, 1L, 5L, 4L), ids(CreditSort.PROFIT, money))
    }

    @Test
    fun `profit needs both figures`() {
        assertNull(BoxOffice(100, null).profit)
        assertEquals(-40L, BoxOffice(10, 50).profit)
    }

    @Test
    fun `money lookups are the most popular films that are out`() {
        assertEquals(listOf(2L, 1L, 4L), PersonCredits.moneyLookups(credits, today))
    }

    @Test
    fun `figures and dates read plainly`() {
        assertEquals("$1.2B", PersonCredits.dollars(1_234_000_000))
        assertEquals("$350M", PersonCredits.dollars(350_000_000))
        assertEquals("−$40M", PersonCredits.dollars(-40_000_000))
        assertEquals("Due 14 May 2027", PersonCredits.dueLabel("2027-05-14"))
        assertNull(PersonCredits.dueLabel(null))
    }
}
