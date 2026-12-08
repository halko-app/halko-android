// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.player.PlaybackProbe.Companion.TrackEntry

class PlaybackProbeTest {
    @Test
    fun `the track line names the one in use among the playable ones`() {
        val line = PlaybackProbe.trackLine(
            listOf(TrackEntry("eng", "ec-3", 6, selected = false), TrackEntry("fra", "ec-3", 2, selected = true)),
        )
        assertEquals("2/2:fra:ec-3:2ch", line)
    }

    @Test
    fun `no track in use reads off, and missing details are left out`() {
        assertEquals("off", PlaybackProbe.trackLine(listOf(TrackEntry("eng", "aac", 2, selected = false))))
        assertEquals("1/1", PlaybackProbe.trackLine(listOf(TrackEntry(null, null, 0, selected = true))))
    }
}
