// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Finds each watchlist title on the servers, several titles at once rather than one after another (Home waits for this
 * at start-up). Each title asks the servers in [servers] order and stops at the first that has it and returns it, as
 * before, so no server is asked more than it was; the order of [titles] is kept. At most [parallel] titles are matched at
 * a time: each lookup reads the catalogue too, and Home's own lookups need a database connection meanwhile.
 */
internal object WatchlistMatch {
    const val PARALLEL = 4

    suspend fun <T, S, R, I> match(
        titles: List<T>,
        servers: List<S>,
        find: suspend (S, T) -> R?,
        fetch: suspend (S, R) -> I?,
        parallel: Int = PARALLEL,
    ): List<Pair<T, I>> = coroutineScope {
        val gate = Semaphore(parallel)
        titles.map { title ->
            async {
                gate.withPermit {
                    servers.firstNotNullOfOrNull { server -> find(server, title)?.let { ref -> fetch(server, ref) } }
                }?.let { title to it }
            }
        }.awaitAll().filterNotNull()
    }
}
