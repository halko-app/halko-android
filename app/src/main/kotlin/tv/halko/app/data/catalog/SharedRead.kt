// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.SoftReference

/**
 * Large catalogue reads, one at a time and shared: askers for the same thing get the same result until the
 * catalogue's revision changes, so Home's rows and a library screen don't each hold their own copy. Results are
 * held softly: they go when memory is short.
 */
class SharedRead<K : Any, V : Any> {
    private val gate = Mutex()
    private val held = java.util.concurrent.ConcurrentHashMap<K, SoftReference<V>>()
    private var at = 0

    /** Lets go of what is held, e.g. when the heap is short: the next asker reads it again. */
    fun clear() = held.clear()

    suspend fun get(key: K, revision: Int, read: suspend () -> V): V = gate.withLock {
        if (revision != at) {
            held.clear()
            at = revision
        }
        held[key]?.get() ?: read().also { held[key] = SoftReference(it) }
    }
}
