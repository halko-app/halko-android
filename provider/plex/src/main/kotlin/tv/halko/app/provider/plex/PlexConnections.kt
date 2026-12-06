// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope

/** Chooses which of a server's advertised addresses to use. */
internal object PlexConnections {

    /** Direct before relay, local before remote, HTTPS before HTTP. */
    fun preferenceOrder(connections: List<PlexConnection>): List<PlexConnection> =
        connections.sortedWith(
            compareBy<PlexConnection>({ it.relay }, { !it.local }, { it.protocol != "https" }),
        )

    /**
     * Probes every candidate in parallel and returns the most preferred one that
     * answered, without waiting for slower, less preferred probes.
     */
    suspend fun pickReachable(
        connections: List<PlexConnection>,
        probe: suspend (PlexConnection) -> Boolean,
    ): PlexConnection? = coroutineScope {
        val ordered = preferenceOrder(connections)
        val probes = ordered.map { c -> async { probe(c) } }
        var winner: PlexConnection? = null
        for (i in ordered.indices) {
            if (probes[i].await()) {
                winner = ordered[i]
                break
            }
        }
        coroutineContext.cancelChildren()
        winner
    }
}
