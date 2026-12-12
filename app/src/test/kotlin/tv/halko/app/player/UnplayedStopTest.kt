// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.SubtitleTrack

class UnplayedStopTest {
    private class Session(override val startPositionMs: Long, override val timelineOffsetMs: Long = 0) : PlaybackSession {
        override val url = "http://192.168.1.20/stream"
        override val headers = emptyMap<String, String>()
        override val isTranscode = false
        override val subtitles = emptyList<SubtitleTrack>()
        override suspend fun reportProgress(positionMs: Long, durationMs: Long, state: PlayerState) {}
        override suspend fun stop(positionMs: Long, durationMs: Long) {}
    }

    @Test
    fun `a session the server resumed keeps its resume point`() {
        // The request named no start: the server chose 25:37 itself.
        assertEquals(1_537_000L, unplayedStopMs(Session(startPositionMs = 1_537_000L)))
    }

    @Test
    fun `a stream that starts part-way is closed at the title's position`() {
        assertEquals(1_537_000L, unplayedStopMs(Session(startPositionMs = 37_000L, timelineOffsetMs = 1_500_000L)))
    }

    @Test
    fun `a session from the beginning closes at the beginning`() {
        assertEquals(0L, unplayedStopMs(Session(startPositionMs = 0L)))
    }
}
