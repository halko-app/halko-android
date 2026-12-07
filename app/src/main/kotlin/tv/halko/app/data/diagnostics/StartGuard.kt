// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.diagnostics

import java.io.File

/**
 * Notices when Halko keeps closing while it loads a big library, so it can start in light mode (no Home rows built
 * from the catalogue, no whole reads) instead of closing again. A start is counted in a small file the moment the
 * first screen opens, before anything is read, and cleared once Home has loaded or the app has run a while. Two earlier
 * starts that never finished, or a start that ran out of memory, make the next one light. It stays light, start after
 * start, until the viewer chooses to try again. Nothing here leaves the device.
 */
class StartGuard(private val dir: File) {
    private val counter = File(dir, "unfinished-starts")
    private val memoryMark = File(dir, "out-of-memory")

    /** Starts before this one that never finished. */
    @Volatile private var before = readCount()

    @Volatile private var begun = false

    /** Set aside so there is room to write the mark when the heap is full. */
    @Volatile private var reserve: ByteArray? = ByteArray(RESERVE_BYTES)

    /**
     * True after [PAUSE_AFTER] unfinished starts in a row: Halko stops reading the libraries from the servers, since
     * reading is probably what keeps closing it, until the viewer rebuilds its copy or tries again.
     */
    @Volatile var paused: Boolean = before >= PAUSE_AFTER
        private set

    /** True when this start is light: the last ones didn't finish, or one ran out of memory. */
    @Volatile var light: Boolean = before >= LIGHT_AFTER || memoryMark.exists()
        private set

    /** Counts this start as unfinished. Call when the first screen opens; later calls do nothing. */
    @Synchronized
    fun begin() {
        if (begun) return
        begun = true
        write(before + 1)
    }

    /** This start got through loading. A light start doesn't clear the count: only [tryAgain] does. */
    @Synchronized
    fun finish() {
        if (!begun) return
        write(if (light) before else 0)
    }

    /** An uncaught [error] is about to close the app: an out-of-memory one marks the next start as light. */
    fun crashed(error: Throwable) {
        if (generateSequence(error) { it.cause }.take(MAX_CAUSES).none { it is OutOfMemoryError }) return
        reserve = null // frees room to write the mark
        runCatching { dir.mkdirs(); memoryMark.writeText("") }
    }

    /** The viewer chose to try again (or to rebuild): leave light mode now and forget the earlier starts. */
    @Synchronized
    fun tryAgain() {
        before = 0
        memoryMark.delete()
        light = false
        paused = false
        write(if (begun) 1 else 0)
    }

    private fun readCount(): Int = runCatching { counter.readText().trim().toInt() }.getOrDefault(0).coerceAtLeast(0)

    private fun write(count: Int) {
        runCatching {
            dir.mkdirs()
            counter.writeText(count.toString())
        }
    }

    companion object {
        /** Unfinished starts before the next one is light. */
        const val LIGHT_AFTER = 2

        /** Unfinished starts before reading the libraries is paused and a rebuild is offered. */
        const val PAUSE_AFTER = 4
        private const val RESERVE_BYTES = 256 * 1024
        private const val MAX_CAUSES = 8

        fun of(context: android.content.Context): StartGuard =
            StartGuard(File(context.applicationContext.filesDir, "diagnostics"))
    }
}
