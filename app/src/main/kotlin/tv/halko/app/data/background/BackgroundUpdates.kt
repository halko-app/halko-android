// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.background

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.HalkoApplication

/**
 * Keeps playlists, the guide and MDBList sync (history and watchlist) up to date while Halko is closed, and tells of
 * watchlist titles that came out or reached a server (Watch Next cards on a TV, a notification on a phone when turned on).
 *
 * A periodic JobScheduler job rather than WorkManager, which would add a library (and Room) for one job. Android
 * starts Halko's process for each run; start-up already refreshes what's due, and the job waits for that work so
 * the process isn't stopped part-way.
 */
object BackgroundUpdates {
    private const val JOB_ID = 4201
    private const val PERIOD_MS = 3 * 60 * 60 * 1000L
    private const val FLEX_MS = 60 * 60 * 1000L
    /** Android stops a job after 10 minutes; finish before then. */
    internal const val RUN_LIMIT_MS = 9 * 60 * 1000L

    /** Schedules the job, or cancels it when [enabled] is off. Scheduling again keeps the existing timing. */
    fun schedule(context: Context, enabled: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            scheduler.cancel(JOB_ID)
            return
        }
        val existing = scheduler.getPendingJob(JOB_ID)
        if (existing != null && existing.intervalMillis == PERIOD_MS) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackgroundUpdateJob::class.java))
            .setPeriodic(PERIOD_MS, FLEX_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true) // survives a reboot (RECEIVE_BOOT_COMPLETED)
            .build()
        runCatching { scheduler.schedule(job) }.onFailure { Log.w("Halko", "Couldn't schedule background updates", it) }
    }
}

class BackgroundUpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as HalkoApplication).container
        work = container.appScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                withTimeoutOrNull(BackgroundUpdates.RUN_LIMIT_MS) {
                    container.started.await()
                    // Each part on its own, so one failing doesn't stop the other.
                    val playlists = launch { runCatching { container.iptvManager.refreshDue() }.onFailure(::rethrowCancel) }
                    val catalogue = launch { runCatching { container.catalog.refreshDue() }.onFailure(::rethrowCancel) }
                    runCatching { container.syncManager.syncIfDue() }.onFailure(::rethrowCancel)
                    // After the sync, which may have brought titles onto the watchlist.
                    runCatching { container.watchlistNotes.check(inBackground = true) }.onFailure(::rethrowCancel)
                    playlists.join()
                    catalogue.join()
                    // And after the libraries are read, which may have brought a watchlist title onto a server.
                    runCatching { container.watchlistNotes.check(inBackground = true) }.onFailure(::rethrowCancel)
                }
            } finally {
                Log.i("Halko", "Background update finished in ${(System.currentTimeMillis() - startedAt) / 1000} s")
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true // try again later
    }

    private fun rethrowCancel(e: Throwable) {
        if (e is CancellationException) throw e
        Log.w("Halko", "Background update failed", e)
    }
}
