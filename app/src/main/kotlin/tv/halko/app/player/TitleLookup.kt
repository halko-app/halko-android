// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The title being started, asked of the server once per start and shared by everything that needs it. The checks made
 * before playback (which server a show is watched on, cinema trailers) are extras: they wait at most [CHECK_LIMIT_MS]
 * for it, and once they have given up, later checks don't wait again. A server that doesn't answer then costs one wait,
 * not one per check, before playback itself is asked for. A failed lookup is no title.
 */
internal class TitleLookup<T : Any>(scope: CoroutineScope, fetch: suspend () -> T) {
    private val result = scope.async {
        try {
            fetch()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    @Volatile private var gaveUp = false

    /** The title for a check made before playback, or null when it failed or didn't come in time. */
    suspend fun forChecks(): T? {
        if (result.isCompleted) return result.await()
        if (gaveUp) return null
        return withTimeoutOrNull(CHECK_LIMIT_MS) { result.await() }.also { if (it == null) gaveUp = true }
    }

    /** The title, however long the server takes; null when the lookup failed. */
    suspend fun await(): T? = result.await()

    companion object {
        const val CHECK_LIMIT_MS = 8_000L
    }
}
