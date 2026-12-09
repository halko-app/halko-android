// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.selects.select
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
     * preferred probe once a better one has answered. Once a direct HTTPS address has answered, better ones get
     * [GRACE_MS] more, then the best direct HTTPS address that answered is used. A relay or plain HTTP address is never
     * taken early: it is used only once every better address has failed, so a slow answer never trades HTTPS for HTTP
     * or a direct address for a relay.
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
        fun best(early: Boolean = false): Int? =
            results.indices.firstOrNull { results[it] == true && (!early || takenEarly(ordered[it])) }
        var picked: Int? = null
        var graceStarted = false
        var pending = ordered.size
        while (pending > 0 && picked == null) {
            val (i, ok) = answers.receive()
            if (i == GRACE_OVER) {
                // An answer that came in with the end of the wait still counts.
                while (true) {
                    val (j, late) = answers.tryReceive().getOrNull() ?: break
                    if (j != GRACE_OVER) results[j] = late
                }
                picked = best(early = true)
                break
            }
            results[i] = ok
            pending--
            // The best address that answered, once every better one has failed: nothing left worth waiting for.
            best()?.takeIf { b -> (0 until b).all { results[it] == false } }?.let { picked = it }
            if (picked == null && ok && takenEarly(ordered[i]) && !graceStarted) {
                graceStarted = true
                launch { delay(GRACE_MS); answers.send(GRACE_OVER to false) }
            }
        }
        coroutineContext.cancelChildren()
        (picked ?: best())?.let(ordered::get)
    }

    /**
     * The address that answered last time, [remembered] (its uri), is tried alongside the full choice ([pickReachable]),
     * and whichever gives an address first is used: a preferred address that never answers then costs nothing. The full
     * choice carries on in [scope] when the remembered one wins, and [better] is told if it finds a more preferred
     * address, for the requests after. Only a direct HTTPS address is taken this way (as [pickReachable] takes one
     * early): a plain HTTP or relay address is never used before every better one has failed. Without such a remembered
     * address that is still advertised, this is [pickReachable].
     */
    suspend fun pickRemembered(
        connections: List<PlexConnection>,
        remembered: String?,
        scope: CoroutineScope,
        probe: suspend (PlexConnection) -> Boolean,
        better: suspend (PlexConnection) -> Unit,
    ): PlexConnection? {
        val last = remembered?.let { uri -> connections.firstOrNull { it.uri == uri } }?.takeIf(::takenEarly)
            ?: return pickReachable(connections, probe)
        val quick = scope.async { probe(last) }
        // The full choice uses the same answer for the remembered address: it is asked once.
        val full = scope.async { pickReachable(connections) { c -> if (c === last) quick.await() else probe(c) } }
        val chosen = try {
            select<PlexConnection?> {
                quick.onAwait { ok -> if (ok) last else full.await() }
                full.onAwait { it }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            quick.cancel()
            full.cancel()
            throw e
        }
        if (chosen === last) {
            scope.launch {
                val best = runCatching { full.await() }.getOrNull() ?: return@launch
                val order = preferenceOrder(connections)
                if (order.indexOf(best) < order.indexOf(last)) better(best)
            }
        } else {
            quick.cancel()
        }
        return chosen
    }

    /** Whether an address may be used before every better one has failed: a direct HTTPS one. */
    fun takenEarly(c: PlexConnection): Boolean = !c.relay && c.protocol == "https"

    private const val GRACE_OVER = -1
}
