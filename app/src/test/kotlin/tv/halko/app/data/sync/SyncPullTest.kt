// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity

class SyncPullTest {

    /** A server with every film in [have], none of them watched; [onMark] runs as each one is marked. */
    private class FakeServer(
        private val have: Set<Long>,
        private val down: Set<Long> = emptySet(),
        private val onMark: suspend (Int) -> Unit = {},
    ) : MediaSource {
        var marked = 0
        var asked = 0
        override val id = SourceId("den")
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
        var unreachable = false
        override suspend fun findLocal(identity: SyncIdentity): MediaRef? {
            asked++
            if (unreachable) throw java.io.IOException("no answer")
            return identity.ids.tmdb?.takeIf { it in have }?.let { MediaRef(id, it.toString()) }
        }
        override suspend fun item(ref: MediaRef) = MediaItem(ref, MediaType.MOVIE, ref.itemId, watchState = WatchState(watched = false))
        override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
            if (ref.itemId.toLong() in down) throw java.io.IOException("timed out")
            onMark(++marked)
        }
    }

    private fun play(tmdb: Long) = SyncEntry(SyncIdentity(MediaType.MOVIE, ExternalIds(tmdb = tmdb)), watchedAtEpochMs = tmdb * 1_000)

    @Test
    fun aLongPullSavesWhatItMarkedAsItGoes() = runTest {
        val server = FakeServer((1L..120L).toSet())
        val saved = ArrayList<List<SyncEcho>>()
        val pulled = SyncPull.markWatched((1L..120L).map(::play), listOf(server), save = { saved += it }, now = { 5L })
        assertEquals(SyncPull.Outcome(120, 0), pulled)
        assertEquals(listOf(50, 50, 20), saved.map { it.size })
        assertEquals(1_000L, saved.first().first().watchedAt)
    }

    @Test
    fun aPullCutOffPartWayStillSavesWhatItHadMarked() = runTest {
        val stuck = CompletableDeferred<Unit>()
        val server = FakeServer((1L..10L).toSet()) { n: Int ->
            if (n == 4) {
                stuck.complete(Unit)
                awaitCancellation()
            }
        }
        val saved = ArrayList<SyncEcho>()
        val job = launch {
            SyncPull.markWatched((1L..10L).map(::play), listOf(server), save = { delay(1); saved += it }, now = { 5L })
        }
        stuck.await()
        job.cancelAndJoin()
        assertEquals(listOf(1_000L, 2_000L, 3_000L), saved.map { it.watchedAt })
    }

    @Test
    fun titlesAServerLacksAreLeftAlone() = runTest {
        val server = FakeServer(setOf(2L))
        val saved = ArrayList<SyncEcho>()
        assertEquals(SyncPull.Outcome(1, 0), SyncPull.markWatched(listOf(play(1), play(2)), listOf(server), save = { saved += it }, now = { 5L }))
        assertEquals(listOf(2_000L), saved.map { it.watchedAt })
    }

    @Test
    fun aServerThatAnswersNothingIsCountedAsFailed() = runTest {
        val server = FakeServer(setOf(1L, 2L)).apply { unreachable = true }
        assertEquals(SyncPull.Outcome(0, 1), SyncPull.markWatched(listOf(play(1), play(2)), listOf(server), save = {}, now = { 5L }))
    }

    @Test
    fun oneTitleAServerRefusesDoesNotHoldTheSyncBack() = runTest {
        val server = FakeServer(setOf(1L, 2L), down = setOf(2L))
        assertEquals(SyncPull.Outcome(1, 0), SyncPull.markWatched(listOf(play(1), play(2)), listOf(server), save = {}, now = { 5L }))
    }

    @Test
    fun theServerThatReportedAPlayIsNotAskedAboutItAgain() = runTest {
        val server = FakeServer(setOf(1L))
        val outcome = SyncPull.markWatched(
            listOf(play(1)), listOf(server), save = {}, skip = mapOf(play(1).identity to setOf(server.id)), now = { 5L },
        )
        assertEquals(SyncPull.Outcome(0, 0), outcome)
        assertEquals(0, server.asked)
    }
}
