// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import android.util.Log

/**
 * One line in the log for each read of many catalogue rows: what was read and for whom, how many rows, how long it
 * took and how much of the heap is in use afterwards. It holds no titles, addresses or names, only counts, so it is
 * safe in a bug report. It is how a memory problem on a big library is traced to the screen that caused it.
 */
internal object ReadLog {
    private const val TAG = "CatalogRead"
    private const val MIN_ROWS = 1_000

    /** Runs [read] and notes it as [what] ("merged MOVIE for online lists"), counting its rows with [rows]. */
    inline fun <T> timed(what: String, rows: (T) -> Int, read: () -> T): T {
        val start = System.nanoTime()
        val result = read()
        note(what, rows(result), (System.nanoTime() - start) / 1_000_000)
        return result
    }

    /** A row count that is always noted: for reads whose cost isn't in the rows they return. */
    const val ALWAYS = Int.MAX_VALUE

    /** Notes [what] if it read many rows, or whatever it read when [always]. */
    fun note(what: String, rows: Int, millis: Long, always: Boolean = false) {
        if (rows < MIN_ROWS && !always) return
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / MB
        val limitMb = runtime.maxMemory() / MB
        Log.d(TAG, "$what: ${if (rows == ALWAYS) "" else "$rows rows "}in $millis ms, heap $usedMb of $limitMb MB")
    }

    private const val MB = 1_048_576L
}
