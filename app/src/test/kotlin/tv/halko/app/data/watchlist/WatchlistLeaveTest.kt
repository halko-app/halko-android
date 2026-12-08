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
import tv.halko.app.core.model.WatchState
import tv.halko.app.provider.SyncIdentity

class WatchlistLeaveTest {
    private fun entry(type: MediaType, tmdb: Long, added: Long = 100, seenUnwatched: Boolean = false) =
        WatchlistEntry(type, tmdb = tmdb, addedAt = added, seenUnwatched = seenUnwatched)

    private fun item(type: MediaType, tmdb: Long, watched: Boolean, lastWatched: Long? = null, status: String? = null) = MediaItem(
        ref = MediaRef(SourceId("den"), "$tmdb"),
        type = type,
        title = "Title $tmdb",
        externalIds = ExternalIds(tmdb = tmdb),
        watchState = WatchState(watched = watched, lastWatchedAtEpochMs = lastWatched),
        showStatus = status,
    )

    private fun id(type: MediaType, tmdb: Long) = SyncIdentity(type, ExternalIds(tmdb = tmdb))

    @Test
    fun `a film marked watched leaves, but an episode, a season or an unwatched film doesn't`() {
        assertTrue(WatchlistLeave.leaves(entry(MediaType.MOVIE, 1), item(MediaType.MOVIE, 1, watched = true), marked = true))
        assertFalse(WatchlistLeave.leaves(entry(MediaType.MOVIE, 1), item(MediaType.MOVIE, 1, watched = false), marked = true))
        assertFalse(WatchlistLeave.leaves(entry(MediaType.MOVIE, 1), item(MediaType.EPISODE, 1, watched = true), marked = true))
    }

    @Test
    fun `a show leaves only once it has ended and every episode is watched`() {
        val show = entry(MediaType.SHOW, 2)
        assertTrue(WatchlistLeave.leaves(show, item(MediaType.SHOW, 2, watched = true, status = "Ended"), marked = true))
        assertTrue(WatchlistLeave.leaves(show, item(MediaType.SHOW, 2, watched = true, status = "canceled"), marked = true))
        assertFalse(WatchlistLeave.leaves(show, item(MediaType.SHOW, 2, watched = true, status = "Returning Series"), marked = true))
        assertFalse(WatchlistLeave.leaves(show, item(MediaType.SHOW, 2, watched = true, status = null), marked = true))
        assertFalse(WatchlistLeave.leaves(show, item(MediaType.SHOW, 2, watched = false, status = "ended"), marked = true))
    }

    @Test
    fun `a title already watched when it was added stays until it is watched again`() {
        val film = entry(MediaType.MOVIE, 1, added = 100)
        assertFalse(WatchlistLeave.leaves(film, item(MediaType.MOVIE, 1, watched = true, lastWatched = 50), marked = false))
        assertFalse(WatchlistLeave.leaves(film, item(MediaType.MOVIE, 1, watched = true, lastWatched = null), marked = false))
        assertTrue(WatchlistLeave.leaves(film, item(MediaType.MOVIE, 1, watched = true, lastWatched = 150), marked = false))
        assertTrue(WatchlistLeave.leaves(film.copy(seenUnwatched = true), item(MediaType.MOVIE, 1, watched = true), marked = false))
    }

    @Test
    fun `the sweep takes watched titles off, remembers unwatched ones, and owes the services nothing`() {
        var data = WatchlistMerge.add(WatchlistData(), entry(MediaType.MOVIE, 1), setOf("trakt"))
        data = WatchlistMerge.delivered(data, "trakt", MediaType.MOVIE, ExternalIds(tmdb = 1), added = true)
        data = WatchlistMerge.add(data, entry(MediaType.MOVIE, 2), emptySet())
        data = WatchlistMerge.add(data, entry(MediaType.MOVIE, 3), emptySet())
        // Film 1 is unwatched on the server today; film 2 was watched before it was added.
        data = WatchlistLeave.sweep(
            data,
            listOf(id(MediaType.MOVIE, 1) to item(MediaType.MOVIE, 1, watched = false), id(MediaType.MOVIE, 2) to item(MediaType.MOVIE, 2, watched = true, lastWatched = 10)),
            now = 200,
        )
        assertTrue(data.find(MediaType.MOVIE, ExternalIds(tmdb = 1))!!.seenUnwatched)
        assertTrue(data.contains(MediaType.MOVIE, ExternalIds(tmdb = 2)))
        // Later it has been watched: it leaves Halko's list only.
        data = WatchlistLeave.sweep(data, listOf(id(MediaType.MOVIE, 1) to item(MediaType.MOVIE, 1, watched = true)), now = 300)
        assertFalse(data.contains(MediaType.MOVIE, ExternalIds(tmdb = 1)))
        assertEquals(emptyList<SyncIdentity>() to emptyList<SyncIdentity>(), WatchlistMerge.owed(data, "trakt"))
        // The service still lists it, but its copy doesn't bring it back.
        data = WatchlistMerge.read(data, "trakt", listOf(id(MediaType.MOVIE, 1)), now = 400)
        assertFalse(data.contains(MediaType.MOVIE, ExternalIds(tmdb = 1)))
        assertTrue(data.contains(MediaType.MOVIE, ExternalIds(tmdb = 3)))
    }
}
