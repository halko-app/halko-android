// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class SpoilersTest {
    private fun episode(watch: WatchState = WatchState(), type: MediaType = MediaType.EPISODE) = MediaItem(
        ref = MediaRef(SourceId("den"), "e1"),
        type = type,
        title = "The one where it happens",
        overview = "Everything is revealed.",
        artwork = Artwork(thumb = "still.jpg", backdrop = "show.jpg", poster = "poster.jpg"),
        watchState = watch,
    )

    @Test
    fun `off by default shows everything`() {
        assertEquals(false, PosterOverlays().hideSpoilers)
        assertEquals("still.jpg", Spoilers.picture(episode(), on = false))
        assertEquals("Everything is revealed.", Spoilers.synopsis(episode(), on = false))
    }

    @Test
    fun `on hides the still and synopsis of an episode not started`() {
        assertEquals("show.jpg", Spoilers.picture(episode(), on = true))
        assertNull(Spoilers.synopsis(episode(), on = true))
    }

    @Test
    fun `a started or watched episode shows everything`() {
        assertEquals("still.jpg", Spoilers.picture(episode(WatchState(positionMs = 60_000)), on = true))
        assertEquals("still.jpg", Spoilers.picture(episode(WatchState(watched = true)), on = true))
    }

    @Test
    fun `films are never hidden`() {
        assertEquals("Everything is revealed.", Spoilers.synopsis(episode(type = MediaType.MOVIE), on = true))
    }
}
