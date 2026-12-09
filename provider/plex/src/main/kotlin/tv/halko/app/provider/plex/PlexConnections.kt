// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/** Chooses which of a server's advertised addresses to use. */
internal object PlexConnections {

    /** Direct before relay, local before remote, HTTPS before HTTP. */
    fun preferenceOrder(connections: List<PlexConnection>): List<PlexConnection> =
        connections.sortedWith(
            compareBy<PlexConnection>({ it.relay }, { !it.local }, { it.protocol != "https" }),
        )

    /**
     * How long a more preferred address may still take once a less preferred one has answered. A local address that
     * can't be reached gives no answer until the probe's own limit (4 s), and waiting that out held the whole of Home back.
     */
    const val GRACE_MS = 750L

    /**
     * Probes every candidate in parallel and returns the most preferred one that answered. It never waits for a less
     * preferred probe once a better one has answered, and waits at most [GRACE_MS] for better ones once any has.
     */
    suspend fun pickReachable(
        connections: List<PlexConnection>,
        probe: suspend (PlexConnection) -> Boolean,
    ): PlexConnection? = coroutineScope {
        val ordered = preferenceOrder(connections)
        if (ordered.isEmpty()) return@coroutineScope null
        // Each probe sends its index and whether it answered; [GRACE_OVER] ends the wait for better ones.
        val answers = Channel<Pair<Int, Boolean>>(ordered.size + 1)
        ordered.forEachIndexed { i, c -> launch { answers.send(i to probe(c)) } }
        val results = arrayOfNulls<Boolean>(ordered.size)
        fun bestAnswered(): Int? = results.indexOfFirst { it == true }.takeIf { it >= 0 }
        var graceStarted = false
        var pending = ordered.size
        while (pending > 0) {
            val (i, ok) = answers.receive()
            if (i == GRACE_OVER) break
            results[i] = ok
            pending--
            // The best address that answered, once every better one has failed: nothing left worth waiting for.
            val best = bestAnswered()
            if (best != null && (0 until best).all { results[it] == false }) break
            if (ok && !graceStarted) {
                graceStarted = true
                launch { delay(GRACE_MS); answers.send(GRACE_OVER to false) }
            }
        }
        coroutineContext.cancelChildren()
        bestAnswered()?.let(ordered::get)
    }

    private const val GRACE_OVER = -1
}
