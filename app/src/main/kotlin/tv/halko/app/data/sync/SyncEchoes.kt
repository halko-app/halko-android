// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity

/** A play a sync copied onto the servers: when it really happened, and when the servers were told. */
@Serializable
data class SyncEcho(
    val type: String,
    val imdb: String? = null,
    val tmdb: Long? = null,
    val tvdb: Long? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val watchedAt: Long,
    val markedAt: Long,
) {
    val identity: SyncIdentity?
        get() = runCatching { MediaType.valueOf(type) }.getOrNull()
            ?.let { SyncIdentity(it, ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb), season, episode) }

    companion object {
        fun of(entry: SyncEntry, markedAt: Long): SyncEcho = with(entry.identity) {
            SyncEcho(type.name, ids.imdb, ids.tmdb, ids.tvdb, season, episode, entry.watchedAtEpochMs, markedAt)
        }
    }
}

/**
 * A server dates a title it's told is watched at that moment. Sent on to a tracking service as it stands, that would
 * record a second play, so those plays are given their real date back first.
 */
object SyncEchoes {
    fun restore(plays: List<SyncEntry>, echoes: List<SyncEcho>): List<SyncEntry> = plays.map { play ->
        val echo = echoes.lastOrNull { e ->
            kotlin.math.abs(play.watchedAtEpochMs - e.markedAt) < SAME_MOMENT_MS && e.identity?.matches(play.identity) == true
        }
        if (echo == null) play else play.copy(watchedAtEpochMs = echo.watchedAt)
    }

    /** [old] and [new] together, without those too old to still be sent. */
    fun remember(old: List<SyncEcho>, new: List<SyncEcho>, now: Long): List<SyncEcho> =
        (old + new).filter { now - it.markedAt < KEPT_MS }.takeLast(MAX_KEPT)

    private const val SAME_MOMENT_MS = 10 * 60_000L
    private const val KEPT_MS = 45L * 24 * 60 * 60_000L
    private const val MAX_KEPT = 1_000
}
