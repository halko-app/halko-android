// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.iptv.PlaylistStatus

class PlaylistUpdateNoteTest {
    @Test
    fun anUpdateThatWorkedSaysSo() = assertEquals("Playlist updated", playlistUpdateNote(PlaylistStatus(lastRefreshEpochMs = 2), before = 1))

    @Test
    fun aFailureGivesItsReason() =
        assertEquals("Update failed: No answer", playlistUpdateNote(PlaylistStatus(error = "No answer"), before = null))

    @Test
    fun aPlaylistRemovedMeanwhileIsNotCalledUpdated() =
        assertEquals("This playlist is no longer available", playlistUpdateNote(null, before = null))

    @Test
    fun anUpdateCutShortIsNotCalledUpdated() =
        assertEquals("The update stopped before it finished", playlistUpdateNote(PlaylistStatus(lastRefreshEpochMs = 1), before = 1))
}
