// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class NowPlayingTest {
    private val ref = MediaRef(SourceId("den"), "1")

    @Test
    fun `an episode names its show, season and number`() {
        val episode = MediaItem(ref, MediaType.EPISODE, "The Lighthouse", showTitle = "Harbour Lights", seasonNumber = 2, episodeNumber = 5)
        assertEquals("Harbour Lights · S2 E5", nowPlayingSubtitle(episode))
    }

    @Test
    fun `a film has no second line`() {
        assertNull(nowPlayingSubtitle(MediaItem(ref, MediaType.MOVIE, "Night Train")))
    }
}
