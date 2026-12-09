// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import java.time.LocalDate
import java.time.ZoneOffset

class WatchlistArrivedTest {
    private fun ms(date: String) = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val now = ms("2027-03-10") + 3_600_000

    private fun film(tmdb: Long? = null, imdb: String? = null, title: String? = "Film $tmdb", added: String = "2027-01-01") =
        WatchlistEntry(MediaType.MOVIE, tmdb = tmdb, imdb = imdb, title = title, addedAt = ms(added))

    private fun copy(source: String, id: String, ids: ExternalIds, added: String?, type: MediaType = MediaType.MOVIE, title: String = "Copy $id") =
        MediaItem(MediaRef(SourceId(source), id), type, title, externalIds = ids, addedAtEpochMs = added?.let(::ms))

    @Test
    fun `a title is matched to server copies by any of its ids, and opens the first server's`() {
        val entries = listOf(film(tmdb = 1), film(imdb = "tt2", title = "Two"), film(tmdb = 3))
        val copies = listOf(
            copy("den", "a", ExternalIds(tmdb = 1), "2027-03-05"),
            copy("loft", "b", ExternalIds(tmdb = 1), "2027-03-01"),
            copy("loft", "c", ExternalIds(imdb = "tt2", tvdb = 9), "2027-03-02"),
            // Same id, other type: not this title.
            copy("den", "d", ExternalIds(tmdb = 3), "2027-03-02", type = MediaType.SHOW),
        )
        val arrivals = WatchlistArrived.arrivals(entries, copies)
        assertEquals(listOf(1L, null), arrivals.map { it.entry.tmdb })
        // The first server in priority order is opened; the arrival is when the earliest copy came.
        assertEquals(MediaRef(SourceId("den"), "a"), arrivals[0].copy)
        assertEquals(ms("2027-03-01"), arrivals[0].at)
        assertEquals("Two", arrivals[1].title)
    }

    @Test
    fun `only a copy added after the title went on the list, and recently, is news`() {
        fun arrival(copyAdded: String?, listed: String = "2027-01-01") =
            WatchlistArrived.arrivals(listOf(film(tmdb = 1, added = listed)), listOf(copy("den", "a", ExternalIds(tmdb = 1), copyAdded)))
                .singleOrNull()
        assertTrue(WatchlistArrived.isNew(arrival("2027-03-09")!!, now))
        // Already on the server when it was put on the list.
        assertFalse(WatchlistArrived.isNew(arrival("2027-02-01", listed = "2027-03-01")!!, now))
        // Long ago, while Halko wasn't opened.
        assertFalse(WatchlistArrived.isNew(arrival("2027-01-20")!!, now))
        // A copy that can't say when it came counts as always there.
        assertEquals(null, arrival(null))
    }

    @Test
    fun `each title is told once, and an out-now note for it is dropped`() {
        val entries = listOf(film(tmdb = 1, title = null), film(tmdb = 2))
        val arrivals = WatchlistArrived.arrivals(entries, listOf(copy("den", "a", ExternalIds(tmdb = 1), "2027-03-08", title = "Dune")))
        val tell = WatchlistArrived.toTell(arrivals, now)
        // A title brought in by a service without a name takes the server's.
        assertEquals("From your watchlist, ready to watch: Dune", WatchlistArrived.message(tell.map { it.title }))
        val after = WatchlistArrived.told(WatchlistData(entries), tell.map { it.entry })
        assertTrue(after.entries[0].arrivedNoted && after.entries[0].outNoted)
        assertFalse(after.entries[1].arrivedNoted)
        assertTrue(WatchlistArrived.toTell(WatchlistArrived.arrivals(after.entries, listOf(copy("den", "a", ExternalIds(tmdb = 1), "2027-03-08"))), now).isEmpty())
    }

    @Test
    fun `cards put new arrivals first and open the server's copy where there is one`() {
        val arrived = film(tmdb = 1, title = "Dune")
        val outOnServer = film(tmdb = 2, title = "Old").copy(released = "2027-03-01")
        val outOnly = film(tmdb = 3, title = "New").copy(released = "2027-03-05")
        val arrivals = WatchlistArrived.arrivals(
            listOf(arrived, outOnServer),
            listOf(copy("den", "a", ExternalIds(tmdb = 1), "2027-03-08"), copy("den", "b", ExternalIds(tmdb = 2), "2026-12-01")),
        )
        val cards = WatchlistArrived.cards(arrivals, listOf(outOnly, outOnServer), now)
        assertEquals(listOf("Dune", "New", "Old"), cards.map { it.title })
        assertEquals(listOf("a", null, "b"), cards.map { it.copy?.itemId })
    }

    @Test
    fun `the launcher row's signature follows only what the row shows`() {
        fun cards(vararg e: WatchlistEntry) = e.map { WatchlistArrived.Card(it, it.title!!, null) }
        val dune = film(tmdb = 1, title = "Dune").copy(poster = "p1")
        val up = film(tmdb = 2, title = "Up")
        val sig = WatchlistArrived.signature(cards(dune, up))
        // Bookkeeping the row doesn't show changes nothing.
        val booked = dune.copy(checkedAt = 5, released = "2027-03-01", pending = setOf("trakt"), seenOn = setOf("simkl"), outNoted = true)
        assertEquals(sig, WatchlistArrived.signature(cards(booked, up)))
        // What it shows does: a name, a picture, the order, the date it was added, the card's link, a title more or less.
        assertFalse(sig == WatchlistArrived.signature(cards(dune.copy(title = "Dune: Part Two"), up)))
        assertFalse(sig == WatchlistArrived.signature(cards(dune.copy(poster = "p2"), up)))
        assertFalse(sig == WatchlistArrived.signature(cards(up, dune)))
        assertFalse(sig == WatchlistArrived.signature(cards(dune.copy(addedAt = 9), up)))
        assertFalse(sig == WatchlistArrived.signature(listOf(WatchlistArrived.Card(dune, "Dune", MediaRef(SourceId("den"), "a")), WatchlistArrived.Card(up, "Up", null))))
        assertFalse(sig == WatchlistArrived.signature(cards(dune)))
        assertFalse(WatchlistArrived.signature(emptyList()) == sig)
        // A title's page link and a server copy's link differ, and the same inputs always give the same answer.
        assertEquals(sig, WatchlistArrived.signature(cards(dune, up)))
    }
}
