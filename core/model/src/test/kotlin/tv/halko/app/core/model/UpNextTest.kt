// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTest {
    private val show = SourceId("s")

    private fun ep(season: Int, number: Int, watched: Boolean = false, positionMs: Long = 0, at: Long? = null) = MediaItem(
        ref = MediaRef(show, "$season-$number"),
        type = MediaType.EPISODE,
        title = "E$number",
        seasonNumber = season,
        episodeNumber = number,
        watchState = WatchState(watched = watched, positionMs = positionMs, lastWatchedAtEpochMs = at),
    )

    @Test
    fun `starts at the first episode of a new show`() {
        assertEquals("1-1", upNextEpisode(listOf(ep(1, 2), ep(1, 1)))?.ref?.itemId)
    }

    @Test
    fun `continues after the last watched episode across seasons`() {
        val episodes = listOf(ep(1, 1, watched = true), ep(1, 2, watched = true), ep(2, 1), ep(2, 2))
        assertEquals("2-1", upNextEpisode(episodes)?.ref?.itemId)
    }

    @Test
    fun `resumes a part-watched episode`() {
        val episodes = listOf(ep(1, 1, watched = true), ep(1, 2, positionMs = 60_000), ep(1, 3))
        val next = upNextEpisode(episodes)!!
        assertEquals("1-2", next.ref.itemId)
        assertEquals("Resume S1 E2", next.episodePlayLabel())
    }

    @Test
    fun `skipped episodes don't pull the button backwards`() {
        val episodes = listOf(ep(1, 1), ep(1, 2, watched = true), ep(1, 3))
        assertEquals("1-3", upNextEpisode(episodes)?.ref?.itemId)
    }

    @Test
    fun `starts again when everything is watched, ignoring specials`() {
        val episodes = listOf(ep(0, 1), ep(1, 1, watched = true), ep(1, 2, watched = true))
        val next = upNextEpisode(episodes)!!
        assertEquals("1-1", next.ref.itemId)
        assertEquals("Play S1 E1", next.episodePlayLabel())
    }

    @Test
    fun `follows the most recently watched episode when dates are known`() {
        // Finished the show, then rewatched S1 E2 last night: carry on from S1 E3.
        val episodes = listOf(ep(1, 1, true, at = 1), ep(1, 2, true, at = 9), ep(1, 3, true, at = 3), ep(1, 4, true, at = 4))
        assertEquals("1-3", upNextEpisode(episodes)?.ref?.itemId)
    }

    @Test
    fun `no episodes means no button`() {
        assertNull(upNextEpisode(emptyList()))
    }

    @Test
    fun `resumes the most recently started episode even after a gap`() {
        val episodes = listOf(ep(1, 1, watched = true, at = 1), ep(1, 2), ep(1, 3, positionMs = 60_000, at = 2))
        assertEquals("1-3", upNextEpisode(episodes)?.ref?.itemId)
    }
}
