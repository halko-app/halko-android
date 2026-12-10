// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The progress reports still on their way to a server. Reports and the stop are sent without waiting, so a pause report
 * made as the viewer leaves could reach the server after the stop and leave it thinking the play goes on. The stop waits
 * for these first; a report that hasn't answered within [waitMs] is not waited for.
 */
internal class ReportsInFlight(private val waitMs: Long = 3_000) {
    private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    fun track(job: Job) {
        jobs += job
        job.invokeOnCompletion { jobs -= job }
    }

    /** Returns once every report sent so far has answered, or after [waitMs]. */
    suspend fun settle() {
        val pending = jobs.toList()
        if (pending.isEmpty()) return
        withTimeoutOrNull(waitMs) { pending.joinAll() }
    }
}
