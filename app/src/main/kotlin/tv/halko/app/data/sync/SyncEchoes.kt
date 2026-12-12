// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.MediaSource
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

/** The pull half of a sync: plays from a tracking service copied onto the servers. */
internal object SyncPull {
    /** How many plays were marked watched, and how many couldn't be because a server failed to answer. */
    data class Outcome(val marked: Int, val failed: Int)

    /**
     * Marks each of [remote] watched on the [sources] that have it unwatched. A server that fails to answer is counted
     * in [Outcome.failed], not taken as not having the title.
     *
     * The echoes go to [save] in batches as it goes, and what is left when it ends or is cut off (the background
     * job's time limit, the app closing). Saved only at the end, a sync stopped part-way would leave those titles
     * dated today on the servers with no echo, and the next sync would send them out again as new plays.
     */
    suspend fun markWatched(
        remote: List<SyncEntry>,
        sources: List<MediaSource>,
        save: suspend (List<SyncEcho>) -> Unit,
        now: () -> Long = System::currentTimeMillis,
    ): Outcome {
        var pulled = 0
        var failed = 0
        val marked = ArrayList<SyncEcho>()
        suspend fun flush() = withContext(NonCancellable) {
            if (marked.isNotEmpty()) {
                save(marked.toList())
                marked.clear()
            }
        }
        try {
            for (entry in remote) {
                for (src in sources) {
                    val done = attempt {
                        val ref = src.findLocal(entry.identity) ?: return@attempt false
                        if (src.item(ref).watchState.watched) return@attempt false
                        src.setWatched(ref, true)
                        true
                    }
                    when (done) {
                        null -> failed++
                        true -> {
                            marked += SyncEcho.of(entry, now())
                            pulled++
                            if (marked.size >= SAVE_EVERY) flush()
                        }
                        false -> Unit
                    }
                }
            }
        } finally {
            flush()
        }
        return Outcome(pulled, failed)
    }

    private const val SAVE_EVERY = 50

    private suspend inline fun <T> attempt(crossinline block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
