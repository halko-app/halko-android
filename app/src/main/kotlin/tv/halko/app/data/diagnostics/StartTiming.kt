// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.diagnostics

import kotlinx.coroutines.CancellationException

/**
 * In a debug build, how long each start-up step and each server's Home request took, logged under the launch timing tag
 * so a slow step shows up in the log. A line names the step and a server's type only, never a server's name or address.
 * Release builds skip it, label included ([tv.halko.app.BuildConfig.DEBUG] is a constant).
 */
object StartTiming {
    inline fun <T> timed(what: () -> String, block: () -> T): T {
        if (!tv.halko.app.BuildConfig.DEBUG) return block()
        val from = System.nanoTime()
        var how = "ended"
        try {
            return block()
        } catch (e: CancellationException) {
            how = "cancelled"
            throw e
        } finally {
            log("${what()} took ${(System.nanoTime() - from) / 1_000_000} ms, $how")
        }
    }

    /** The line, with when it was written in ms since the process started. Unit tests run without Android's log and clock: it is skipped there. */
    fun log(line: String) {
        runCatching {
            android.util.Log.d("LaunchTiming", "$line at ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms")
        }
    }
}
