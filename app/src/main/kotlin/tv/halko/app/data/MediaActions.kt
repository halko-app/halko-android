// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.provider.MediaSource.Capability

/**
 * What can be done to a title from anywhere it's shown (the hold-OK menu, the title page): watched state, the
 * watchlist, and taking it off Continue Watching. The watchlist is the server's own when it has one (Silo),
 * otherwise MDBList's when connected. Screens watch [changes] to refresh after an action.
 */
class MediaActions(
    private val registry: SourceRegistry,
    private val sync: SyncManager,
    /** Keeps the local catalogue in step with a watched change. */
    private val onWatched: suspend (tv.halko.app.core.model.MediaRef, Boolean) -> Unit = { _, _ -> },
    /** The other servers' entries merged into a Continue watching card ([HomeAggregator.continueCopies]). */
    private val continueCopies: (tv.halko.app.core.model.MediaRef) -> List<MediaItem> = { emptyList() },
) {
    private val _changes = MutableStateFlow(0)
    /** Bumped after every change, so lists and pages can reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** The last watched-state change, so long lists can update one card instead of reloading. */
    data class WatchedChange(val ref: tv.halko.app.core.model.MediaRef, val watched: Boolean, val id: Int)

    private val _lastWatched = MutableStateFlow<WatchedChange?>(null)
    val lastWatched: StateFlow<WatchedChange?> = _lastWatched.asStateFlow()

    private fun source(item: MediaItem) = registry[item.ref.source]

    fun canMarkWatched(item: MediaItem): Boolean =
        source(item)?.let { Capability.MARK_WATCHED in it.capabilities } == true && item.type != MediaType.SEASON

    fun canHideFromContinue(item: MediaItem): Boolean =
        source(item)?.let { Capability.HIDE_CONTINUE in it.capabilities } == true

    /** The title as its server has it now, with its streams and progress; null when it couldn't be read. */
    suspend fun reread(item: MediaItem): MediaItem? = source(item)?.let { s -> attempt { s.item(item.ref) } }

    /** Whether a watchlist entry applies to a title at all, known before [inWatchlist] has read it. */
    fun watchlistApplies(item: MediaItem): Boolean {
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return false
        val source = source(item) ?: return false
        return Capability.WATCHLIST_EDIT in source.capabilities || sync.hasWatchlist
    }

    /** Whether a favourites entry applies to a title at all, known before [isFavourite] has read it. */
    fun favouritesApply(item: MediaItem): Boolean =
        (item.type == MediaType.MOVIE || item.type == MediaType.SHOW) &&
            source(item)?.let { Capability.FAVOURITES in it.capabilities } == true

    /**
     * The episode a show's or season's Play starts: the one in progress, or the next after the last watched. Null
     * when there is none or it couldn't be read.
     */
    suspend fun nextToPlay(item: MediaItem): MediaItem? {
        val s = source(item) ?: return null
        return when (item.type) {
            MediaType.SHOW -> attempt { s.upNext(item.ref) }
            MediaType.SEASON -> attempt { s.children(item.ref) }?.let { tv.halko.app.core.model.upNextEpisode(it) }
            else -> null
        }
    }

    /** Whether a film or show is on the watchlist; null when there's no watchlist to use (or it's an episode). */
    suspend fun inWatchlist(item: MediaItem): Boolean? {
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return null
        val source = source(item) ?: return null
        if (Capability.WATCHLIST_EDIT in source.capabilities) return attempt { source.inWatchlist(item.ref) }
        if (!sync.hasWatchlist) return null
        val identity = attempt { source.syncIdentity(item.ref) } ?: return null
        return attempt { sync.watchlistContains(identity) }
    }

    /** Adds to or removes from the watchlist. Throws when it fails, so callers can say so. */
    suspend fun setInWatchlist(item: MediaItem, add: Boolean) {
        val source = source(item) ?: return
        if (Capability.WATCHLIST_EDIT in source.capabilities) {
            source.setInWatchlist(item.ref, add)
        } else {
            val identity = source.syncIdentity(item.ref) ?: return
            if (add) sync.addToWatchlist(identity) else sync.removeFromWatchlist(identity)
        }
        _changes.update { it + 1 }
    }

    /** Whether a title is a favourite; null when its server has no favourites (or it's an episode or season). */
    suspend fun isFavourite(item: MediaItem): Boolean? {
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return null
        val source = source(item)?.takeIf { Capability.FAVOURITES in it.capabilities } ?: return null
        return attempt { source.isFavourite(item.ref) }
    }

    /** Makes a title a favourite or not. Throws when it fails, so callers can say so. */
    suspend fun setFavourite(item: MediaItem, favourite: Boolean) {
        source(item)?.setFavourite(item.ref, favourite) ?: return
        _changes.update { it + 1 }
    }

    suspend fun setWatched(item: MediaItem, watched: Boolean) {
        source(item)?.setWatched(item.ref, watched) ?: return
        onWatched(item.ref, watched)
        _changes.update { it + 1 }
        _lastWatched.value = WatchedChange(item.ref, watched, _changes.value)
    }

    fun canRate(item: MediaItem): Boolean =
        source(item)?.let { Capability.RATE in it.capabilities } == true &&
            item.type in setOf(MediaType.MOVIE, MediaType.SHOW, MediaType.SEASON, MediaType.EPISODE)

    /** The profile's rating, 1–10, or null when unrated (or it couldn't be read). */
    suspend fun rating(item: MediaItem): Int? = source(item)?.let { s -> attempt { s.userRating(item.ref) } }

    /** Sets or (null) clears the rating. Throws when it fails, so callers can say so. */
    suspend fun setRating(item: MediaItem, rating: Int?) {
        source(item)?.setUserRating(item.ref, rating) ?: return
    }

    /**
     * Shuffle play: every episode of a show or season, or every film and episode of a collection, in random
     * order. Returns the first to play (the rest are queued), or null when there's nothing to play.
     */
    suspend fun shuffle(item: MediaItem): tv.halko.app.core.model.MediaRef? {
        val s = source(item) ?: return null
        val episodes = when (item.type) {
            MediaType.SHOW -> s.children(item.ref).flatMap { season -> attempt { s.children(season.ref) }.orEmpty() }
            MediaType.SEASON -> s.children(item.ref)
            else -> emptyList()
        }
        return queue(episodes)
    }

    suspend fun shuffle(group: tv.halko.app.core.model.MediaGroup): tv.halko.app.core.model.MediaRef? =
        queue(registry[group.ref.source]?.groupItems(group).orEmpty())

    private fun queue(items: List<MediaItem>): tv.halko.app.core.model.MediaRef? {
        val order = items.filter { it.type == MediaType.MOVIE || it.type == MediaType.EPISODE }.map { it.ref }.shuffled()
        tv.halko.app.player.PlayQueue.start(order)
        return order.firstOrNull()
    }

    /** The theme tune's URL for a title page, or null when the server has none. */
    suspend fun themeMusic(item: MediaItem): String? = source(item)?.let { attempt { it.themeMusic(item.ref) } }

    /** Takes the card off Continue watching on its own server and on every other server whose entry it stands for. */
    suspend fun hideFromContinue(item: MediaItem) {
        try {
            hideEverywhere(listOf(item) + continueCopies(item.ref), registry::get)
        } finally {
            // Even a partial failure changes the row.
            _changes.update { it + 1 }
        }
    }

    companion object {
        /**
         * Takes each of [entries] off Continue watching on its server, where the server can. Every entry is tried; the
         * first failure is thrown afterwards. True when any server took one off.
         */
        suspend fun hideEverywhere(
            entries: List<MediaItem>,
            sourceOf: (tv.halko.app.core.model.SourceId) -> tv.halko.app.provider.MediaSource?,
        ): Boolean {
            var failure: Exception? = null
            var hidden = false
            for (entry in entries) {
                val source = sourceOf(entry.ref.source)?.takeIf { Capability.HIDE_CONTINUE in it.capabilities } ?: continue
                try {
                    source.hideFromContinueWatching(entry.ref)
                    hidden = true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = e
                }
            }
            failure?.let { throw it }
            return hidden
        }
    }
}
