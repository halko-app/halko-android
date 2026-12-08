// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Stop reports still on their way to a server, by source. A new session on that server waits for them first: a server
 * that handles an old session's "stopped" after the new session has begun can end the new one (Plex ends the device's
 * running transcode a second or two later, and the player meets a missing segment). The wait is bounded, so a server
 * that never answers delays a start by at most [limitMs].
 */
internal class PendingStops(private val limitMs: Long = 5_000) {
    private val jobs = mutableMapOf<String, MutableSet<Job>>()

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
        /** One for the whole app: a stop sent by a player that has closed still holds back the next one. */
        val shared = PendingStops()
    }
}
