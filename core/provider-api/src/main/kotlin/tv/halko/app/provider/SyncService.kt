// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType

/**
 * How watch-tracking services identify a title: a movie by its own ids; an episode
 * by its show's ids plus season and episode numbers (the Trakt/MDBList convention).
 */
data class SyncIdentity(
    val type: MediaType,
    val ids: ExternalIds,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val isUsable: Boolean
        get() = !ids.isEmpty && when (type) {
            MediaType.MOVIE, MediaType.SHOW -> true
            MediaType.EPISODE -> season != null && episode != null
            else -> false
        }

    /** Whether both name the same title or episode, matched on any shared IMDb, TMDB or TVDB id. */
    fun matches(other: SyncIdentity): Boolean =
        type == other.type && season == other.season && episode == other.episode && (
            (ids.imdb != null && ids.imdb == other.ids.imdb) ||
                (ids.tmdb != null && ids.tmdb == other.ids.tmdb) ||
                (ids.tvdb != null && ids.tvdb == other.ids.tvdb)
            )
}

/** One play: what was watched and when. */
data class SyncEntry(val identity: SyncIdentity, val watchedAtEpochMs: Long)

data class ScrobbleEvent(
    val action: Action,
    val identity: SyncIdentity,
    /** 0–100. */
    val progressPercent: Float,
) {
    enum class Action { START, PAUSE, STOP }
}

/**
 * A watch-tracking service (MDBList, Trakt, Simkl).
 * Items are matched by [SyncIdentity], never by source-specific ids.
 */
interface SyncService {
    val kind: String

    /** Account label for the settings screen, e.g. the username. Validates the credentials. */
    suspend fun accountName(): String

    /** Plays recorded on the service since [sinceEpochMs] (null = everything). */
    suspend fun pullWatched(sinceEpochMs: Long?): List<SyncEntry>

    suspend fun pushWatched(entries: List<SyncEntry>)

    /** Movies and shows on the service's watchlist, newest first. */
    suspend fun pullWatchlist(): List<SyncIdentity> = emptyList()

    /** Adds a movie or show to the service's watchlist. */
    suspend fun addToWatchlist(identity: SyncIdentity) {}

    suspend fun removeFromWatchlist(identity: SyncIdentity) {}

    /** Scores from other sites for a film or show (Metacritic, Letterboxd, Trakt…), when the service has them. */
    suspend fun ratings(identity: SyncIdentity): List<tv.halko.app.core.model.Rating> = emptyList()

    /** Live "now playing" status. */
    suspend fun scrobble(event: ScrobbleEvent) {}
}
