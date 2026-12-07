// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A step that can take minutes the first time, such as matching a watchlist against a large library, which first reads
 * the whole library. A screen waits [waitMs] for it, shows everything else, and is told through [onLate] when the result
 * arrives, so it can load again and pick the result up. The step runs in [scope], not in the caller, so a caller that
 * is cancelled and starts again joins the work already under way instead of beginning it over (which would never finish).
 */
internal class SlowStep<T>(
    private val scope: CoroutineScope,
    private val waitMs: Long,
    private val fallback: T,
    private val onLate: () -> Unit,
) {
    private class Done<T>(val value: T)

    /** A failing step must end only itself, whatever kind of scope it was given. */
    private val work = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private var run: Deferred<T>? = null
    private var runKey: Any? = null
    private var gaveUp = false

    /**
     * The step's result if it comes within the wait, or one already waiting from last time; otherwise [fallback]. [key]
     * names what the step is started from (for a watchlist, the profile and its servers): work under way or a result
     * waiting for a different key is dropped, never handed to the new caller.
     */
    suspend fun get(key: Any?, start: suspend () -> T): T {
        val job = synchronized(this) {
            run?.takeIf { runKey == key } ?: let {
                run?.cancel()
                gaveUp = false
                runKey = key
                work.async { start() }.also { started ->
                    run = started
                    started.invokeOnCompletion { cause -> if (cause == null && takeGaveUp(started)) onLate() }
                }
            }
        }
        val done: Done<T>? = try {
            if (job.isCompleted) Done(job.await()) else withTimeoutOrNull(waitMs) { Done(job.await()) }
        } catch (e: CancellationException) {
            // The work was dropped for a newer key while this caller carries on: it gets the fallback.
            if (job.isCancelled && currentCoroutineContext().isActive) return fallback
            throw e
        } catch (e: Exception) {
            forget(job)
            return fallback
        }
        if (done != null) {
            forget(job)
            return done.value
        }
        synchronized(this) { if (run === job) gaveUp = true }
        // It may have finished between the wait ending and the flag being set: then nobody else will say so.
        if (job.isCompleted && !job.isCancelled && takeGaveUp(job)) onLate()
        return fallback
    }

    /** Whether a caller gave up on [job] and is still waiting to hear; only the current run counts. */
    private fun takeGaveUp(job: Deferred<T>): Boolean = synchronized(this) {
        if (run !== job) false else gaveUp.also { gaveUp = false }
    }

    private fun forget(job: Deferred<T>) {
        synchronized(this) { if (run === job) run = null }
    }
}
