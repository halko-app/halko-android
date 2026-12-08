// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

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
        assertTrue(tv.halko.app.data.watchlist.WatchlistDates.due(entry("2027-01-01", now, title = null), now, "2026-12-08"))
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
}
