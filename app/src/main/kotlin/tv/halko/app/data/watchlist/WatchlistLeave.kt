// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.SyncIdentity

/**
 * When a watched title leaves Halko's own watchlist (the setting [WatchlistOptions.leaveWhenWatched]): a film once watched,
 * a show once it has ended and every episode is watched. Only Halko's list changes: nothing is owed to the services,
 * which keep their own rules, and the removal is kept so their copy doesn't bring the title back.
 *
 * A title already watched when it was added (to watch again) stays: it leaves when the viewer marks it watched in
 * Halko, or once a server has shown it unwatched and later watched, or watched after it was added.
 */
object WatchlistLeave {
    private val ENDED = setOf("ended", "canceled", "cancelled")

    /** Whether a server's airing status means no more episodes are coming. */
    fun ended(status: String?): Boolean = status?.trim()?.lowercase()?.replace(' ', '_') in ENDED

    /** Whether [item] is watched the way that takes it off: a watched film, or an ended show with every episode watched. */
    fun watchedForGood(item: MediaItem): Boolean = item.watchState.watched && when (item.type) {
        MediaType.MOVIE -> true
        MediaType.SHOW -> ended(item.showStatus)
        else -> false
    }

    /**
     * Whether [entry] leaves, given a server's copy [item]. [marked]: the viewer has just marked it watched in Halko.
     */
    fun leaves(entry: WatchlistEntry, item: MediaItem, marked: Boolean): Boolean {
        if (item.type != entry.type || !watchedForGood(item)) return false
        if (marked || entry.seenUnwatched) return true
        val last = item.watchState.lastWatchedAtEpochMs ?: return false
        return last >= entry.addedAt
    }

    /** [data] without [identity]'s title, owed to no service. */
    fun leave(data: WatchlistData, identity: SyncIdentity, now: Long): WatchlistData =
        WatchlistMerge.remove(data, identity.type, identity.ids, services = emptySet(), now = now)

    /**
     * Goes through the server copies found for watchlist titles ([found]): watched ones leave, unwatched ones are
     * remembered as seen unwatched. Titles not found are left as they are.
     */
    fun sweep(data: WatchlistData, found: List<Pair<SyncIdentity, MediaItem>>, now: Long): WatchlistData {
        var out = data
        for ((identity, item) in found) {
            val entry = out.find(identity.type, identity.ids) ?: continue
            out = when {
                leaves(entry, item, marked = false) -> leave(out, identity, now)
                !item.watchState.watched && !entry.seenUnwatched ->
                    out.copy(entries = out.entries.map { if (it === entry) it.copy(seenUnwatched = true) else it })
                else -> out
            }
        }
        return out
    }
}
