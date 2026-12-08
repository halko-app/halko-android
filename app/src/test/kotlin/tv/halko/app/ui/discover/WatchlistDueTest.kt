// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.HomeContent
import tv.halko.app.data.HomeRow
import tv.halko.app.data.watchlist.WatchlistEntry

class WatchlistDueTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day
    private fun entry(released: String?, checked: Long, title: String? = "Film") =
        WatchlistEntry(MediaType.MOVIE, tmdb = 1, title = title, poster = "p", addedAt = 0, released = released, checkedAt = checked)

    @Test
    fun `missing names and unchecked dates are looked up`() {
        assertTrue(tv.halko.app.data.watchlist.WatchlistDates.due(entry(null, 0), now, "2026-12-08"))
        assertTrue(tv.halko.app.data.watchlist.WatchlistDates.due(entry("2027-01-01", now - 2 * day, title = null), now, "2026-12-08"))
    }

    @Test
    fun `a title TMDB could not fill in waits a day before it is tried again`() {
        val due = tv.halko.app.data.watchlist.WatchlistDates::due
        // Tried just now, and again within the day: left alone, whether the name or the picture is missing.
        assertFalse(due(entry(null, now, title = null), now, "2026-12-08"))
        assertFalse(due(entry(null, now - day / 2, title = null), now, "2026-12-08"))
        assertFalse(due(entry(null, now - day / 2).copy(poster = null), now, "2026-12-08"))
        // A day on, it is tried again, even if it is already out.
        assertTrue(due(entry("2026-01-01", now - day - 1, title = null), now, "2026-12-08"))
        // Never tried: at once.
        assertTrue(due(entry(null, 0, title = null), now, "2026-12-08"))
    }

    @Test
    fun `a lookup that finds nothing is remembered, and keeps what the entry had`() {
        val settled = tv.halko.app.data.watchlist.WatchlistDates::settled
        val e = entry("2027-01-01", 0, title = null).copy(year = 2027, poster = "p")
        val failed = settled(e, null, null, now)
        assertEquals(now, failed.checkedAt)
        assertEquals(e.copy(checkedAt = now), failed)
        // With no date known either, the entry isn't looked up again for a week.
        val noDate = settled(entry(null, 0), null, null, now)
        assertEquals(now, noDate.checkedAt)
        assertFalse(tv.halko.app.data.watchlist.WatchlistDates.due(noDate, now + day, "2026-12-08"))
        // A lookup that finds something fills in only what was missing.
        val found = settled(entry(null, 0, title = null).copy(poster = null), discoverTitle("Film", "2027-02-02"), "2027-02-02", now)
        assertEquals("Film", found.title)
        assertEquals("poster-path", found.poster)
        assertEquals("2027-02-02", found.released)
        assertEquals(now, found.checkedAt)
    }

    private fun discoverTitle(name: String, released: String?) =
        tv.halko.app.discover.DiscoverTitle(1, MediaType.MOVIE, name, 2027, null, "poster-path", null, null, released)

    @Test
    fun `lookups are shared between missing details and date checks, oldest first`() {
        val pick = tv.halko.app.data.watchlist.WatchlistDates::pick
        fun missing(tmdb: Long) = entry(null, 0, title = null).copy(tmdb = tmdb)
        fun stale(tmdb: Long, checked: Long) = entry("2027-06-01", checked).copy(tmdb = tmdb)
        val today = "2026-12-08"
        val lots = (1L..30L).map(::missing)
        val dates = (101L..108L).map { stale(it, now - (161 - it) * day) }
        // Thirty titles with no details can't use up every lookup: half are kept for the date checks.
        val picked = pick(lots + dates, now, today, 10)
        assertEquals(10, picked.size)
        assertEquals(5, picked.count { it.tmdb!! > 100 })
        // The oldest checks go first.
        assertEquals(listOf(101L, 102L, 103L, 104L, 105L), picked.filter { it.tmdb!! > 100 }.map { it.tmdb })
        // With few dates due, the rest of the lookups go to the missing details.
        val few = pick(lots + dates.take(2), now, today, 10)
        assertEquals(8, few.count { it.tmdb!! <= 100 })
        assertEquals(2, few.count { it.tmdb!! > 100 })
        // With no dates due, all of them do; titles tried today are not picked at all.
        assertEquals(10, pick(lots, now, today, 10).size)
        assertTrue(pick(lots.map { it.copy(checkedAt = now) }, now, today, 10).isEmpty())
        // Few lookups still leave one for a date.
        assertEquals(1, pick(lots + dates, now, today, 1).count { it.tmdb!! > 100 })
    }

    @Test
    fun `a date still to come is checked again after a week, one already out is left`() {
        assertFalse(tv.halko.app.data.watchlist.WatchlistDates.due(entry("2027-01-01", now - day), now, "2026-12-08"))
        assertTrue(tv.halko.app.data.watchlist.WatchlistDates.due(entry("2027-01-01", now - 8 * day), now, "2026-12-08"))
        assertFalse(tv.halko.app.data.watchlist.WatchlistDates.due(entry("2026-01-01", now - 80 * day), now, "2026-12-08"))
    }

    @Test
    fun `a watchlist with titles no server has still gets its row`() {
        val none = HomeContent(emptyList(), emptySet())
        assertTrue(none.withWatchlistEnd(saved = true).rows.single().end == HomeRow.End.WATCHLIST)
        assertTrue(none.withWatchlistEnd(saved = false).rows.isEmpty())
    }

    @Test
    fun `the sync line says what the watchlists moved, and nothing when nothing did`() {
        org.junit.Assert.assertEquals("Watchlist: 12 in, 3 out", tv.halko.app.data.sync.SyncManager.WatchlistMoved(12, 3).line)
        org.junit.Assert.assertNull(tv.halko.app.data.sync.SyncManager.WatchlistMoved(0, 0).line)
    }

    @Test
    fun `looked-up details go onto the list as it is now, keeping what a sync changed meanwhile`() {
        val before = entry(null, 0, title = null).copy(pending = setOf("trakt"))
        val looked = before.copy(title = "Film", year = 2027, released = "2027-01-01", checkedAt = now)
        // While TMDB answered, a sync delivered the title to the service.
        val now = tv.halko.app.data.watchlist.WatchlistData(listOf(before.copy(pending = emptySet(), seenOn = setOf("trakt"))))
        val after = tv.halko.app.data.watchlist.WatchlistDates.withDetails(now, listOf(looked)).entries.single()
        org.junit.Assert.assertEquals("Film", after.title)
        org.junit.Assert.assertEquals("2027-01-01", after.released)
        org.junit.Assert.assertEquals(emptySet<String>(), after.pending)
        org.junit.Assert.assertEquals(setOf("trakt"), after.seenOn)
    }

    @Test
    fun `a failed lookup's marker doesn't blank details that arrived meanwhile`() {
        val before = entry("2027-01-01", 0, title = null).copy(poster = null)
        // The lookup failed and left only its time; meanwhile the page's lookup named the title.
        val marker = before.copy(checkedAt = now)
        val current = tv.halko.app.data.watchlist.WatchlistData(listOf(before.copy(title = "Film", poster = "p")))
        val after = tv.halko.app.data.watchlist.WatchlistDates.withDetails(current, listOf(marker)).entries.single()
        assertEquals("Film", after.title)
        assertEquals("p", after.poster)
        assertEquals(now, after.checkedAt)
    }
}
