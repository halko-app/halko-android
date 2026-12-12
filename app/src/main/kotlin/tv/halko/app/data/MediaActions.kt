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
 * watchlist, and taking it off Continue Watching. The watchlist is the server's own when it has one (Silo) and the
 * tracking services' when connected; a title is on it when either has it. Screens watch [changes] to refresh after an
 * action.
 */
class MediaActions(
    private val registry: SourceRegistry,
    private val sync: SyncManager,
    /** Keeps the local catalogue in step with a watched change. */
    private val onWatched: suspend (tv.halko.app.core.model.MediaRef, Boolean, tv.halko.app.core.model.MediaRef?) -> Unit = { _, _, _ -> },
    /** The other servers' entries merged into a Continue watching card ([HomeAggregator.continueCopies]). */
    private val continueCopies: (tv.halko.app.core.model.MediaRef) -> List<MediaItem> = { emptyList() },
    /** Every catalogued server copy of a title ([tv.halko.app.data.catalog.CatalogManager.copiesOf]). */
    private val copies: suspend (MediaItem) -> List<MediaItem> = { emptyList() },
) {
    private val _changes = MutableStateFlow(0)
    /** Bumped after every change, so lists and pages can reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** The last watched-state change, so long lists can update one card instead of reloading. */
    data class WatchedChange(val ref: tv.halko.app.core.model.MediaRef, val watched: Boolean, val id: Int)

    private val _lastWatched = MutableStateFlow<WatchedChange?>(null)
    val lastWatched: StateFlow<WatchedChange?> = _lastWatched.asStateFlow()

    private fun source(item: MediaItem) = registry[item.ref.source]

    /** A change that can't be made, with words fit to show the viewer. */
    class ActionUnavailable(message: String) : Exception(message)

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
            // A server's up-next is usually empty once every episode is watched: start again from the first, as a
            // season does.
            MediaType.SHOW -> attempt { s.upNext(item.ref) } ?: firstEpisode(item)
            MediaType.SEASON -> attempt { s.children(item.ref) }?.let { tv.halko.app.core.model.upNextEpisode(it) }
            else -> null
        }
    }

    /** A show's first episode: from its first regular season (specials only when there is nothing else). */
    private suspend fun firstEpisode(show: MediaItem): MediaItem? {
        val s = source(show) ?: return null
        val seasons = attempt { s.children(show.ref) }.orEmpty().sortedBy { it.seasonNumber ?: 0 }
        val season = seasons.firstOrNull { it.seasonNumber != 0 } ?: seasons.firstOrNull() ?: return null
        return attempt { s.children(season.ref) }.orEmpty().minWithOrNull(compareBy { it.episodeNumber ?: 0 })
    }

    /**
     * Whether a film or show is on the watchlist: the server's own or a tracking service's, since Home's Watchlist row
     * shows both. Null when there's no watchlist to use (or it's an episode), or a list couldn't be read and none
     * says yes.
     */
    suspend fun inWatchlist(item: MediaItem): Boolean? {
        if (item.type != MediaType.MOVIE && item.type != MediaType.SHOW) return null
        val source = source(item) ?: return null
        val own = if (Capability.WATCHLIST_EDIT in source.capabilities) {
            answerOf(attempt { source.inWatchlist(item.ref) })
        } else {
            WatchlistAnswer.NotUsed
        }
        val service = if (own == WatchlistAnswer.Read(true) || !sync.hasWatchlist) {
            WatchlistAnswer.NotUsed
        } else {
            val identity = attempt { source.syncIdentity(item.ref) }
            if (identity == null) WatchlistAnswer.NotUsed else answerOf(attempt { sync.watchlistContains(identity) })
        }
        return watchlistAnswer(own, service)
    }

    /**
     * Adds to the server's own watchlist when it has one, otherwise the tracking services'. Removes from every list
     * that has the title. Throws when a change fails, so callers can say so.
     */
    suspend fun setInWatchlist(item: MediaItem, add: Boolean) {
        val source = source(item) ?: throw ActionUnavailable(SERVER_GONE)
        val own = Capability.WATCHLIST_EDIT in source.capabilities
        if (add) {
            if (own) source.setInWatchlist(item.ref, true)
            else sync.addToWatchlist(source.syncIdentity(item.ref) ?: throw ActionUnavailable(NO_IDS))
        } else {
            var removed = false
            if (own && attempt { source.inWatchlist(item.ref) } != false) {
                source.setInWatchlist(item.ref, false)
                removed = true
            }
            if (sync.hasWatchlist) {
                val identity = attempt { source.syncIdentity(item.ref) }
                if (identity != null && (!own || attempt { sync.watchlistContains(identity) } != false)) {
                    sync.removeFromWatchlist(identity)
                    removed = true
                }
            }
            if (!removed) return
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
        (source(item) ?: throw ActionUnavailable(SERVER_GONE)).setFavourite(item.ref, favourite)
        _changes.update { it + 1 }
    }

    /**
     * Marks a title watched or unwatched on its own server and on every other server that has a copy, so a merged card
     * follows. Every copy is tried; the first failure is thrown afterwards.
     */
    suspend fun setWatched(item: MediaItem, watched: Boolean) {
        // The profile that marked it: the servers can take a while, and a switch meanwhile isn't this profile's.
        val profileId = sync.local.profileId
        val others = attempt { copies(item) }.orEmpty() + continueCopies(item.ref)
        try {
            markEverywhere(item, others, watched, registry::get) { ref ->
                val entry = if (ref == item.ref) item else others.firstOrNull { it.ref == ref }
                onWatched(ref, watched, entry?.takeIf { it.type == MediaType.EPISODE }?.showRef)
            }
            if (watched && (item.type == MediaType.MOVIE || item.type == MediaType.SHOW)) {
                source(item)?.let { s -> attempt { s.syncIdentity(item.ref) } }?.let { identity ->
                    attempt { sync.markedWatched(identity, item.copy(watchState = item.watchState.copy(watched = true)), profileId) }
                }
            }
        } finally {
            // Even a partial failure changes the cards.
            _changes.update { it + 1 }
            _lastWatched.value = WatchedChange(item.ref, watched, _changes.value)
        }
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
     * order. Returns the first to play (the rest are queued), or null when there's nothing to play or the server
     * doesn't answer.
     */
    suspend fun shuffle(item: MediaItem): tv.halko.app.core.model.MediaRef? {
        val s = source(item) ?: return null
        val episodes = when (item.type) {
            MediaType.SHOW -> attempt { s.children(item.ref) }?.flatMap { season -> attempt { s.children(season.ref) }.orEmpty() }
            MediaType.SEASON -> attempt { s.children(item.ref) }
            else -> emptyList()
        } ?: return null
        return queue(episodes)
    }

    suspend fun shuffle(group: tv.halko.app.core.model.MediaGroup): tv.halko.app.core.model.MediaRef? =
        queue(registry[group.ref.source]?.let { s -> attempt { s.groupItems(group) } } ?: return null)

    private fun queue(items: List<MediaItem>): tv.halko.app.core.model.MediaRef? {
        val order = items.filter { it.type == MediaType.MOVIE || it.type == MediaType.EPISODE }.map { it.ref }.shuffled()
        tv.halko.app.player.PlayQueue.start(order)
        return order.firstOrNull()
    }

    /** The theme tune's URL for a title page, or null when the server has none. */
    suspend fun themeMusic(item: MediaItem): String? = source(item)?.let { attempt { it.themeMusic(item.ref) } }

    /**
     * Takes the card off Continue watching on its own server and on every other server whose entry it stands for.
     * Throws [ActionUnavailable] when no server had it to take off, so the viewer is told rather than left guessing.
     */
    suspend fun hideFromContinue(item: MediaItem) {
        try {
            hideEverywhere(listOf(item) + continueCopies(item.ref), registry::get)
        } finally {
            // Even a partial failure changes the row.
            _changes.update { it + 1 }
        }
    }

    companion object {
        /** What the viewer is told when no server had the card on its Continue watching to take off. */
        const val NOT_ON_CONTINUE = "Its server can't take this one off Continue watching. Watching it, or marking it watched, moves it on."

        /**
         * Takes each of [entries] off Continue watching on its server, where the server can. Every entry is tried; the
         * first failure is thrown afterwards. True when any server took one off; false when none of their servers can
         * take things off. [ActionUnavailable] when servers that can were asked and none had it.
         */
        suspend fun hideEverywhere(
            entries: List<MediaItem>,
            sourceOf: (tv.halko.app.core.model.SourceId) -> tv.halko.app.provider.MediaSource?,
        ): Boolean {
            var failure: Exception? = null
            var hidden = false
            var asked = false
            for (entry in entries) {
                val source = sourceOf(entry.ref.source)?.takeIf { Capability.HIDE_CONTINUE in it.capabilities } ?: continue
                asked = true
                try {
                    if (source.hideFromContinueWatching(entry.ref)) hidden = true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = e
                }
            }
            failure?.let { throw it }
            if (asked && !hidden) throw ActionUnavailable(NOT_ON_CONTINUE)
            return hidden
        }

        /**
         * Marks [item] watched or unwatched on its server, then each of [copies] on another server that can mark. A copy
         * is sent even when it looks that way already: the catalogue's watched state can be out of date. Every copy is
         * tried; the first failure is thrown afterwards. [marked] hears each one changed. [ActionUnavailable] when
         * [item]'s own server is gone.
         */
        suspend fun markEverywhere(
            item: MediaItem,
            copies: List<MediaItem>,
            watched: Boolean,
            sourceOf: (tv.halko.app.core.model.SourceId) -> tv.halko.app.provider.MediaSource?,
            marked: suspend (tv.halko.app.core.model.MediaRef) -> Unit,
        ) {
            val own = sourceOf(item.ref.source) ?: throw ActionUnavailable(SERVER_GONE)
            val others = copies.filter { it.ref != item.ref }.distinctBy { it.ref }
                .mapNotNull { copy -> sourceOf(copy.ref.source)?.takeIf { Capability.MARK_WATCHED in it.capabilities }?.let { copy to it } }
            var failure: Exception? = null
            for ((entry, source) in listOf(item to own) + others) {
                try {
                    source.setWatched(entry.ref, watched)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = e
                    continue
                }
                marked(entry.ref)
            }
            failure?.let { throw it }
        }
    }
}

/** One watchlist's answer for a title: not in use, read, or a read that failed. */
sealed interface WatchlistAnswer {
    data object NotUsed : WatchlistAnswer
    data object Failed : WatchlistAnswer
    data class Read(val member: Boolean) : WatchlistAnswer
}

private fun answerOf(member: Boolean?): WatchlistAnswer =
    if (member == null) WatchlistAnswer.Failed else WatchlistAnswer.Read(member)

/**
 * A title is on the watchlist when either list says so. When a list in use couldn't be read and none says yes, the
 * answer is unknown (null), as it is when neither list is in use.
 */
fun watchlistAnswer(server: WatchlistAnswer, service: WatchlistAnswer): Boolean? {
    val used = listOf(server, service).filter { it != WatchlistAnswer.NotUsed }
    return when {
        used.isEmpty() -> null
        used.any { it == WatchlistAnswer.Read(true) } -> true
        used.any { it == WatchlistAnswer.Failed } -> null
        else -> false
    }
}

private const val SERVER_GONE = "This title's server isn't available right now."
private const val NO_IDS = "This title can't be matched on your watchlist service."
