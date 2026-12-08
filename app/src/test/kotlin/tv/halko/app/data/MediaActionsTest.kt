// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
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

class MediaActionsTest {

    private class FakeSource(
        name: String,
        private val refuses: Boolean = false,
        canHide: Boolean = true,
        /** Answers that it had nothing to take off, as a server does when the card is no longer on its Home. */
        private val lacks: Boolean = false,
        canMark: Boolean = true,
    ) : MediaSource {
        val hidden = ArrayList<String>()
        val marked = ArrayList<Pair<String, Boolean>>()
        override val id = SourceId(name)
        override val capabilities = (if (canHide) setOf(MediaSource.Capability.HIDE_CONTINUE) else emptySet()) +
            (if (canMark) setOf(MediaSource.Capability.MARK_WATCHED) else emptySet())
        override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
            if (refuses) error("refused")
            marked += ref.itemId to watched
        }
        override suspend fun hideFromContinueWatching(ref: MediaRef): Boolean {
            if (refuses) error("refused")
            if (lacks) return false
            hidden += ref.itemId
            return true
        }
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private fun entry(source: String, id: String) = MediaItem(MediaRef(SourceId(source), id), MediaType.EPISODE, "Pilot")

    @Test
    fun aMergedCardIsTakenOffEveryServerBehindIt() = runTest {
        val den = FakeSource("den")
        val attic = FakeSource("attic")
        val sources = listOf(den, attic).associateBy { it.id }

        assertTrue(MediaActions.hideEverywhere(listOf(entry("den", "1"), entry("attic", "a1")), sources::get))
        assertEquals(listOf("1"), den.hidden)
        assertEquals(listOf("a1"), attic.hidden)
    }

    @Test
    fun oneServerRefusingStillTakesTheOthersOffThenSaysSo() = runTest {
        val den = FakeSource("den", refuses = true)
        val attic = FakeSource("attic")
        val sources = listOf(den, attic).associateBy { it.id }

        try {
            MediaActions.hideEverywhere(listOf(entry("den", "1"), entry("attic", "a1")), sources::get)
            fail("expected the refusal")
        } catch (e: IllegalStateException) {
            assertEquals("refused", e.message)
        }
        assertEquals(listOf("a1"), attic.hidden)
    }

    @Test
    fun serversThatCantHideAreLeftAlone() = runTest {
        val den = FakeSource("den", canHide = false)
        assertFalse(MediaActions.hideEverywhere(listOf(entry("den", "1"), entry("gone", "2")), mapOf(den.id to den)::get))
        assertEquals(emptyList<String>(), den.hidden)
    }

    @Test
    fun aRemovalThatTakesNothingOffSaysSo() = runTest {
        val den = FakeSource("den", lacks = true)
        val attic = FakeSource("attic", lacks = true)
        val sources = listOf(den, attic).associateBy { it.id }

        try {
            MediaActions.hideEverywhere(listOf(entry("den", "1"), entry("attic", "a1")), sources::get)
            fail("expected to be told nothing was removed")
        } catch (e: MediaActions.ActionUnavailable) {
            assertEquals(MediaActions.NOT_ON_CONTINUE, e.message)
        }
    }

    @Test
    fun oneServerTakingItOffIsEnough() = runTest {
        val den = FakeSource("den", lacks = true)
        val attic = FakeSource("attic")
        val sources = listOf(den, attic).associateBy { it.id }

        assertTrue(MediaActions.hideEverywhere(listOf(entry("den", "1"), entry("attic", "a1")), sources::get))
        assertEquals(listOf("a1"), attic.hidden)
    }

    private fun film(source: String, id: String, watched: Boolean) =
        MediaItem(MediaRef(SourceId(source), id), MediaType.MOVIE, "Heron Bay", watchState = WatchState(watched = watched))

    @Test
    fun markingUnwatchedReachesEveryServersCopy() = runTest {
        val den = FakeSource("den")
        val attic = FakeSource("attic")
        val sources = listOf(den, attic).associateBy { it.id }
        val noted = ArrayList<MediaRef>()

        MediaActions.markEverywhere(film("den", "1", watched = true), listOf(film("attic", "a1", watched = true)), false, sources::get) { noted += it }

        assertEquals(listOf("1" to false), den.marked)
        assertEquals(listOf("a1" to false), attic.marked)
        assertEquals(listOf("1", "a1"), noted.map { it.itemId })
    }

    @Test
    fun markingWatchedReachesEveryCopyWhateverTheCatalogueThinksButNotServersThatCantMark() = runTest {
        val den = FakeSource("den")
        val attic = FakeSource("attic")
        val loft = FakeSource("loft", canMark = false)
        val sources = listOf(den, attic, loft).associateBy { it.id }

        MediaActions.markEverywhere(
            film("den", "1", watched = false),
            listOf(film("den", "1", watched = false), film("attic", "a1", watched = true), film("loft", "l1", watched = false)),
            true,
            sources::get,
        ) {}

        assertEquals(listOf("1" to true), den.marked)
        // The catalogue's copy may be out of date, so it's sent anyway.
        assertEquals(listOf("a1" to true), attic.marked)
        assertEquals(emptyList<Pair<String, Boolean>>(), loft.marked)
    }

    @Test
    fun oneServerRefusingStillMarksTheOthersThenSaysSo() = runTest {
        val den = FakeSource("den", refuses = true)
        val attic = FakeSource("attic")
        val sources = listOf(den, attic).associateBy { it.id }
        val noted = ArrayList<MediaRef>()

        try {
            MediaActions.markEverywhere(film("den", "1", watched = true), listOf(film("attic", "a1", watched = true)), false, sources::get) { noted += it }
            fail("expected the refusal")
        } catch (e: IllegalStateException) {
            assertEquals("refused", e.message)
        }
        assertEquals(listOf("a1" to false), attic.marked)
        assertEquals(listOf("a1"), noted.map { it.itemId })
    }

    @Test
    fun aTitleWhoseServerIsGoneSaysSo() = runTest {
        try {
            MediaActions.markEverywhere(film("gone", "1", watched = true), emptyList(), false, { null }) {}
            fail("expected to be told the server is gone")
        } catch (e: MediaActions.ActionUnavailable) {
            // The viewer is told; nothing else to check.
        }
    }
}
