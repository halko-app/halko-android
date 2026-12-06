// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import android.util.Log

/**
 * Decides whether a read of many catalogue rows may go ahead. Used heap includes garbage nobody has collected yet, so
 * a read that looks too big is checked again after a collection; and while a read runs its estimated size is held, so
 * two reads that start together can't both be passed against the same free heap.
 */
class ReadBudget(
    private val maxBytes: () -> Long = { Runtime.getRuntime().maxMemory() },
    private val usedBytes: () -> Long = { Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } },
    private val collect: () -> Unit = { System.gc() },
    private val note: (String) -> Unit = { Log.w("CatalogRead", it) },
    /** True in light mode: no whole read goes ahead. */
    private val blocked: () -> Boolean = { false },
    /** Lets go of results kept for reuse, which they can be read again; called before a collection when the heap is short. */
    private val dropCached: () -> Unit = {},
) {
    private var held = 0L

    /** Whether [rows] would fit now, without holding anything. */
    fun fits(rows: Long, asker: String): Boolean {
        val cost = LibraryLoad.bytesFor(rows)
        return synchronized(this) { room(cost, asker) }
    }

    /** Runs [read] with room for [rows] held, or returns null without running it when they won't fit. */
    inline fun <T> reading(rows: Long, asker: String, read: () -> T): T? {
        val cost = claim(rows, asker) ?: return null
        try {
            return read()
        } finally {
            release(cost)
        }
    }

    fun claim(rows: Long, asker: String): Long? {
        val cost = LibraryLoad.bytesFor(rows)
        return synchronized(this) {
            if (!room(cost, asker)) return null
            held += cost
            cost
        }
    }

    fun release(cost: Long) = synchronized(this) { held -= cost }

    private fun room(cost: Long, asker: String): Boolean {
        if (blocked()) return false
        if (LibraryLoad.fits(cost, maxBytes(), usedBytes() + held)) return true
        dropCached()
        collect()
        if (LibraryLoad.fits(cost, maxBytes(), usedBytes() + held)) return true
        note("skipped $asker: ${cost / LibraryLoad.BYTES_PER_ROW} rows won't fit in the free heap")
        return false
    }
}
