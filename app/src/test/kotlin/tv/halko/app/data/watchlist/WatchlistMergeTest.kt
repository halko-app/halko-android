// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.SyncIdentity

class WatchlistMergeTest {
    private fun film(tmdb: Long, at: Long = tmdb, title: String? = "Film $tmdb") = WatchlistEntry(MediaType.MOVIE, tmdb = tmdb, title = title, addedAt = at)
    private fun id(tmdb: Long) = SyncIdentity(MediaType.MOVIE, ExternalIds(tmdb = tmdb))
    private val ids = { tmdb: Long -> ExternalIds(tmdb = tmdb) }

    @Test
    fun `adding works without any service and is owed to the connected ones`() {
        val alone = WatchlistMerge.add(WatchlistData(), film(1), emptySet())
        assertTrue(alone.contains(MediaType.MOVIE, ids(1)))
        val synced = WatchlistMerge.add(WatchlistData(), film(1), setOf("trakt"))
        assertEquals(listOf(id(1)) to emptyList<SyncIdentity>(), WatchlistMerge.owed(synced, "trakt"))
    }

    @Test
    fun `a reply fills in the IDs an entry lacked`() {
        val imdbOnly = WatchlistEntry(MediaType.MOVIE, imdb = "tt123", addedAt = 1)
        val data = WatchlistMerge.read(
            WatchlistData(listOf(imdbOnly)), "trakt",
            listOf(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt123", tmdb = 42))), now = 5,
        )
        assertEquals(42L, data.entries.single().tmdb)
        assertEquals("tt123", data.entries.single().imdb)
    }

    @Test
    fun `two entries a reply shows to be one title become one`() {
        val byImdb = WatchlistEntry(MediaType.MOVIE, imdb = "tt123", addedAt = 2)
        val byTmdb = WatchlistEntry(MediaType.MOVIE, tmdb = 42, title = "Film", addedAt = 1, pending = setOf("simkl"))
        val data = WatchlistMerge.read(
            WatchlistData(listOf(byImdb, byTmdb)), "trakt",
            listOf(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt123", tmdb = 42))), now = 5,
        )
        val one = data.entries.single()
        assertEquals("Film", one.title)
        assertEquals(setOf("simkl"), one.pending)
        assertTrue(data.removals.isEmpty())
    }

    @Test
    fun `newest first, no duplicates, at most the cap`() {
        var data = WatchlistData()
        (1L..(WatchlistMerge.CAP + 3L)).forEach { data = WatchlistMerge.add(data, film(it), emptySet()) }
        data = WatchlistMerge.add(data, film(WatchlistMerge.CAP + 3L, title = null), emptySet())
        assertEquals(WatchlistMerge.CAP, data.entries.size)
        assertEquals(WatchlistMerge.CAP + 3L, data.entries.first().tmdb)
        assertEquals("Film ${WatchlistMerge.CAP + 3}", data.entries.first().title)
    }

    @Test
    fun `a removal is owed, and an old copy from a service doesn't bring the title back`() {
        var data = WatchlistMerge.add(WatchlistData(), film(1), setOf("trakt"))
        data = WatchlistMerge.delivered(data, "trakt", MediaType.MOVIE, ids(1), added = true)
        data = WatchlistMerge.remove(data, MediaType.MOVIE, ids(1), setOf("trakt"), now = 100)
        assertEquals(emptyList<SyncIdentity>() to listOf(id(1)), WatchlistMerge.owed(data, "trakt"))
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 200)
        assertFalse(data.contains(MediaType.MOVIE, ids(1)))
        data = WatchlistMerge.read(data, "trakt", emptyList(), now = 300)
        assertEquals(emptyList<SyncIdentity>(), WatchlistMerge.owed(data, "trakt").second)
    }

    @Test
    fun `a service's own titles come here, and ones removed there go here too`() {
        var data = WatchlistMerge.read(WatchlistData(), "trakt", listOf(id(1), id(2)), now = 10)
        assertEquals(setOf(1L, 2L), data.entries.mapNotNull { it.tmdb }.toSet())
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 20)
        assertEquals(listOf(1L), data.entries.map { it.tmdb })
    }

    @Test
    fun `a title another service still holds, or still owed, stays`() {
        var data = WatchlistMerge.read(WatchlistData(), "trakt", listOf(id(1)), now = 10)
        data = WatchlistMerge.read(data, "simkl", listOf(id(1)), now = 10)
        data = WatchlistMerge.read(data, "trakt", emptyList(), now = 20)
        assertTrue(data.contains(MediaType.MOVIE, ids(1)))
        var owed = WatchlistMerge.add(WatchlistData(), film(2), setOf("trakt"))
        owed = WatchlistMerge.read(owed, "trakt", emptyList(), now = 20)
        assertTrue(owed.contains(MediaType.MOVIE, ids(2)))
    }

    @Test
    fun `a failed reply changes nothing, and an empty one is doubted when many were there`() {
        var data = WatchlistMerge.read(WatchlistData(), "trakt", (1L..7L).map(::id), now = 10)
        assertEquals(data, WatchlistMerge.read(data, "trakt", null, now = 20))
        assertEquals(data, WatchlistMerge.read(data, "trakt", emptyList(), now = 20))
    }

    @Test
    fun `a removal stays until the title is added again`() {
        val year = 365L * 24 * 60 * 60 * 1000
        var data = WatchlistMerge.add(WatchlistData(), film(1), emptySet())
        data = WatchlistMerge.remove(data, MediaType.MOVIE, ids(1), setOf("trakt"), now = 0)
        data = WatchlistMerge.read(data, "simkl", listOf(id(1)), now = year)
        assertFalse(data.contains(MediaType.MOVIE, ids(1)))
        assertEquals(1, data.removals.size)
        data = WatchlistMerge.add(data, film(1), emptySet())
        assertTrue(data.contains(MediaType.MOVIE, ids(1)))
        assertEquals(emptyList<WatchlistRemoval>(), data.removals)
    }

    @Test
    fun `a title added again on a service after its removal reached there comes back`() {
        var data = WatchlistMerge.read(WatchlistData(), "trakt", listOf(id(1)), now = 10)
        data = WatchlistMerge.remove(data, MediaType.MOVIE, ids(1), setOf("trakt"), now = 20)
        data = WatchlistMerge.delivered(data, "trakt", MediaType.MOVIE, ids(1), added = false)
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 30)
        assertFalse("a slow copy from before the removal reached it", data.contains(MediaType.MOVIE, ids(1)))
        data = WatchlistMerge.read(data, "trakt", emptyList(), now = 40)
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 50)
        assertTrue(data.contains(MediaType.MOVIE, ids(1)))
        assertEquals(emptyList<WatchlistRemoval>(), data.removals)
    }

    @Test
    fun `a title that left when watched stays off while the service still lists it`() {
        var data = WatchlistMerge.read(WatchlistData(), "trakt", listOf(id(1)), now = 10)
        data = WatchlistLeave.leave(data, id(1), now = 20)
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 30)
        assertFalse(data.contains(MediaType.MOVIE, ids(1)))
        data = WatchlistMerge.read(data, "trakt", emptyList(), now = 40)
        data = WatchlistMerge.read(data, "trakt", listOf(id(1)), now = 50)
        assertTrue("added on the service again to watch again", data.contains(MediaType.MOVIE, ids(1)))
    }

    @Test
    fun `only the newest removals are kept`() {
        var data = WatchlistData()
        (1L..(WatchlistMerge.REMOVALS_CAP + 2L)).forEach {
            data = WatchlistMerge.add(data, film(it), emptySet())
            data = WatchlistMerge.remove(data, MediaType.MOVIE, ids(it), emptySet(), now = it)
        }
        assertEquals(WatchlistMerge.REMOVALS_CAP, data.removals.size)
        assertEquals(3L, data.removals.first().tmdb)
    }

    @Test
    fun `the page splits ready, coming soon by date, and out elsewhere`() {
        val entries = listOf(
            film(1, at = 1).copy(released = "2027-05-14"),
            film(2, at = 2).copy(released = "2026-12-25"),
            film(3, at = 3).copy(released = "2020-01-01"),
            film(4, at = 4).copy(released = "2027-01-01"),
            film(5, at = 5),
        )
        val parts = WatchlistParts.of(entries, "2026-12-08") { it.tmdb == 4L }
        assertEquals(listOf(4L), parts.ready.map { it.tmdb })
        assertEquals(listOf(2L, 1L), parts.comingSoon.map { it.tmdb })
        assertEquals(listOf(5L, 3L), parts.elsewhere.map { it.tmdb })
    }

    @Test
    fun `a title a service can't hold stops being owed there, and a removal elsewhere still takes it off`() {
        val imdbOnly = WatchlistEntry(MediaType.MOVIE, imdb = "tt0000001", addedAt = 1)
        var data = WatchlistMerge.add(WatchlistData(), imdbOnly, setOf("trakt", "tmdb"))
        data = WatchlistMerge.delivered(data, "trakt", MediaType.MOVIE, imdbOnly.ids, added = true)
        data = WatchlistMerge.unsupported(data, "tmdb", MediaType.MOVIE, imdbOnly.ids, added = true)
        assertEquals(emptyList<SyncIdentity>() to emptyList<SyncIdentity>(), WatchlistMerge.owed(data, "tmdb"))
        assertFalse("tmdb" in data.entries.single().seenOn)
        // Removed on Trakt: nothing else holds it, so it goes.
        data = WatchlistMerge.read(data, "trakt", listOf(id(99)), now = 5)
        assertFalse(data.contains(MediaType.MOVIE, imdbOnly.ids))
    }

    @Test
    fun `a new sign-in forgets the last account, so its first reply removes nothing`() {
        var data = WatchlistData()
        (1L..3L).forEach { data = WatchlistMerge.read(data, "tmdb", listOf(id(1), id(2), id(3)), now = 1) }
        data = WatchlistMerge.remove(data, MediaType.MOVIE, ids(3), setOf("tmdb"), now = 2)
        data = WatchlistMerge.forget(data, "tmdb")
        assertEquals(emptyList<SyncIdentity>() to emptyList<SyncIdentity>(), WatchlistMerge.owed(data, "tmdb"))
        // Another account, holding one other title: the first two stay.
        data = WatchlistMerge.read(data, "tmdb", listOf(id(7)), now = 3)
        assertEquals(setOf(1L, 2L, 7L), data.entries.map { it.tmdb }.toSet())
    }
}
