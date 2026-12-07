// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.SourceId

/**
 * Which servers have each title on screen, for the server badges. Cards drawn together are looked up together ([look],
 * through the catalogue's id indexes), and the answers for the titles seen most recently are kept, so memory follows
 * what is on screen, not the size of the catalogue. A card shows its own server until its answer arrives.
 */
class ServerBadges(
    scope: CoroutineScope,
    /** The servers of a few titles at once; null when they can't be looked up now (light mode, an error). */
    private val look: suspend (List<MediaItem>) -> ServerHosts?,
    private val keep: Int = KEEP,
) {
    private class Ask(val item: MediaItem, val answer: CompletableDeferred<List<SourceId>>)

    private val asks = Channel<Ask>(Channel.UNLIMITED)
    private val known = object : LinkedHashMap<String, List<SourceId>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SourceId>>?) = size > keep
    }
    private val _generation = MutableStateFlow(0)
    /**
     * Moves on with [clear]: cards on screen look their titles up again, and an answer looked up before a change isn't
     * kept after it.
     */
    val generation: StateFlow<Int> = _generation.asStateFlow()

    init {
        scope.launch { serve() }
    }

    /** The servers known to have [item], or null until it has been looked up. */
    fun cached(item: MediaItem): List<SourceId>? =
        if (!item.externalIds.any()) listOf(item.ref.source) else synchronized(known) { known[key(item)] }

    /** The servers that have [item]: its own first, then the others. */
    suspend fun of(item: MediaItem): List<SourceId> {
        cached(item)?.let { return it }
        val ask = Ask(item, CompletableDeferred())
        asks.send(ask)
        return try {
            ask.answer.await()
        } catch (e: CancellationException) {
            // The card left the screen: its title isn't looked up after all.
            ask.answer.cancel()
            throw e
        }
    }

    /** The catalogue changed: titles are looked up again when next drawn. */
    fun clear() {
        synchronized(known) {
            known.clear()
            _generation.value++
        }
    }

    private suspend fun serve() {
        while (true) {
            val first = asks.receive()
            // The other cards of a row or a page ask within a frame or two.
            delay(GATHER_MS)
            val batch = mutableListOf(first)
            while (batch.size < BATCH) batch += asks.tryReceive().getOrNull() ?: break
            // Cards scrolled past while they waited.
            batch.removeAll { it.answer.isCancelled }
            if (batch.isEmpty()) continue
            val asked = _generation.value
            val hosts = try {
                look(batch.map { it.item })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            for (ask in batch) {
                val answer = hosts?.of(ask.item) ?: listOf(ask.item.ref.source)
                if (hosts != null) synchronized(known) { if (_generation.value == asked) known[key(ask.item)] = answer }
                ask.answer.complete(answer)
            }
        }
    }

    private fun key(item: MediaItem) = "${item.type}|${item.ref.source.value}|${item.ref.itemId}"

    private fun tv.halko.app.core.model.ExternalIds.any() = imdb != null || tmdb != null || tvdb != null

    companion object {
        /** Titles whose servers are kept: several screens' worth of posters. */
        const val KEEP = 2_000
        private const val BATCH = 200
        private const val GATHER_MS = 32L
    }
}
