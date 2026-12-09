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
 * Finds each watchlist title on the servers, all titles and servers at once rather than one request after another (Home
 * waits for this at start-up). A title is taken from the first server in [servers] order that has it and returns it,
 * as before; the order of [titles] is kept. At most [parallel] requests run at a time, to stay gentle on the servers.
 */
internal object WatchlistMatch {
    const val PARALLEL = 8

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
                val refs = servers.map { server -> async { gate.withPermit { find(server, title) } } }
                var item: I? = null
                for ((i, ref) in refs.withIndex()) {
                    val r = ref.await() ?: continue
                    item = gate.withPermit { fetch(servers[i], r) }
                    if (item != null) break
                }
                refs.forEach { it.cancel() }
                item?.let { title to it }
            }
        }.awaitAll().filterNotNull()
    }
}
