// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.core.model.MediaRef

/**
 * Stop reports still on their way to a server, by source. A new session on that server waits for them first: a server
 * that handles an old session's "stopped" after the new session has begun can end the new one (Plex ends the device's
 * running transcode a second or two later, and the player meets a missing segment). The wait is bounded, so a server
 * that never answers delays a start by at most [limitMs].
 *
 * It also keeps the position each stop sent, for a short while ([TRUST_STOP_MS]): a server can take longer than the wait
 * to take a stop in (Plex, ending a conversion, has taken nine seconds), and a title reopened before then would resume
 * from the server's older point. Positions are kept per Halko profile: each profile can be a different user on the
 * server, with its own resume point.
 */
internal class PendingStops(
    private val limitMs: Long = 5_000,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val jobs = mutableMapOf<String, MutableSet<Job>>()
    private val positions = mutableMapOf<Pair<String, MediaRef>, Pair<Long, Long>>()

    /**
     * [profile]'s stop for [ref] was sent at [positionMs]; null when the play finished, which leaves no resume point.
     */
    fun stopped(profile: String, ref: MediaRef, positionMs: Long?) {
        synchronized(positions) {
            if (positionMs == null) positions.remove(profile to ref) else positions[profile to ref] = positionMs to now()
        }
    }

    /**
     * Where [profile]'s last stop for [ref] left it, if that was recent enough that the server may not have taken it
     * in.
     */
    fun resumeAt(profile: String, ref: MediaRef): Long? = synchronized(positions) {
        positions[profile to ref]?.takeIf { (_, at) -> now() - at <= TRUST_STOP_MS }?.first
    }

    fun track(source: String, job: Job) {
        synchronized(jobs) { jobs.getOrPut(source) { mutableSetOf() }.add(job) }
        job.invokeOnCompletion {
            synchronized(jobs) {
                jobs[source]?.let { set -> set.remove(job); if (set.isEmpty()) jobs.remove(source) }
            }
        }
    }

    suspend fun await(source: String) {
        val pending = synchronized(jobs) { jobs[source]?.toList() } ?: return
        withTimeoutOrNull(limitMs) { pending.joinAll() }
    }

    fun isEmpty(): Boolean = synchronized(jobs) { jobs.isEmpty() }

    companion object {
        /** How long a stop's position is preferred over what the server says. */
        const val TRUST_STOP_MS = 60_000L

        /** One for the whole app: a stop sent by a player that has closed still holds back the next one. */
        val shared = PendingStops()
    }
}
