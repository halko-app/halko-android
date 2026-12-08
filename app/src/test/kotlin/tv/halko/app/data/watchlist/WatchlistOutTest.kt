// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import java.time.LocalDate
import java.time.ZoneOffset

class WatchlistOutTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.parse("2027-03-10")
    private fun ms(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun film(tmdb: Long, released: String?, added: String = "2027-01-01", title: String? = "Film $tmdb", told: Boolean = false) =
        WatchlistEntry(MediaType.MOVIE, tmdb = tmdb, title = title, addedAt = ms(added), released = released, outNoted = told)

    @Test
    fun `a title counts as out on its date, not the day before`() {
        assertTrue(WatchlistOut.isJustOut(film(1, "2027-03-10"), today, zone))
        assertFalse(WatchlistOut.isJustOut(film(1, "2027-03-11"), today, zone))
        assertFalse(WatchlistOut.isJustOut(film(1, null), today, zone))
        assertFalse(WatchlistOut.isJustOut(film(1, "not a date"), today, zone))
    }

    @Test
    fun `only a date after the title was added, and recent, counts`() {
        // Already out when added (an old film put on the list to watch): nothing to tell.
        assertFalse(WatchlistOut.isJustOut(film(1, "2027-03-01", added = "2027-03-05"), today, zone))
        assertFalse(WatchlistOut.isJustOut(film(1, "2027-03-05", added = "2027-03-05"), today, zone))
        // Out long ago, while Halko wasn't opened: too late to be news.
        assertFalse(WatchlistOut.isJustOut(film(1, "2027-02-01", added = "2026-06-01"), today, zone))
        assertTrue(WatchlistOut.isJustOut(film(1, "2027-02-08", added = "2026-06-01"), today, zone))
    }

    @Test
    fun `each title is told once, and needs a name to be told`() {
        val entries = listOf(film(1, "2027-03-09"), film(2, "2027-03-08", told = true), film(3, "2027-03-07", title = null), film(4, "2027-03-02"))
        assertEquals(listOf(4L, 1L), WatchlistOut.toTell(entries, today, zone).map { it.tmdb })
        val after = WatchlistOut.told(WatchlistData(entries), WatchlistOut.toTell(entries, today, zone))
        assertEquals(emptyList<WatchlistEntry>(), WatchlistOut.toTell(after.entries, today, zone))
        assertFalse(after.entries.first { it.tmdb == 3L }.outNoted)
    }

    @Test
    fun `Watch Next cards are the newest titles out, told or not, at most five`() {
        val entries = (1L..7L).map { film(it, "2027-03-0$it", told = it % 2 == 0L) } + film(8, "2027-04-01")
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), WatchlistOut.cards(entries, today, zone).map { it.tmdb })
    }

    @Test
    fun `the note names up to three titles`() {
        fun named(vararg names: String) = names.mapIndexed { i, n -> film(i.toLong(), "2027-03-01", title = n) }
        assertEquals("Out now from your watchlist: Dune", WatchlistOut.message(named("Dune")))
        assertEquals("Out now from your watchlist: Dune and Up", WatchlistOut.message(named("Dune", "Up")))
        assertEquals("Out now from your watchlist: A, B and C", WatchlistOut.message(named("A", "B", "C")))
        assertEquals("Out now from your watchlist: A, B and 2 more", WatchlistOut.message(named("A", "B", "C", "D")))
    }

    @Test
    fun `a date a week or less away is checked daily, further away weekly`() {
        val day = 24L * 60 * 60 * 1000
        val now = ms("2027-03-10")
        fun e(released: String, checkedDaysAgo: Long) =
            WatchlistEntry(MediaType.MOVIE, tmdb = 1, title = "F", poster = "p", addedAt = 0, released = released, checkedAt = now - checkedDaysAgo * day - 1)
        assertTrue(WatchlistDates.due(e("2027-03-15", 1), now, "2027-03-10"))
        assertFalse(WatchlistDates.due(e("2027-04-15", 1), now, "2027-03-10"))
        assertTrue(WatchlistDates.due(e("2027-04-15", 7), now, "2027-03-10"))
    }
}
