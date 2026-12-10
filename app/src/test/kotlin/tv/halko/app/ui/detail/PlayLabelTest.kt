// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

class PlayLabelTest {
    private fun film(position: Long = 0, watched: Boolean = false) = MediaItem(
        MediaRef(SourceId("den"), "1"), MediaType.MOVIE, "Film",
        watchState = WatchState(positionMs = position, watched = watched),
    )

    @Test
    fun `no progress anywhere plays`() {
        assertEquals("Play", film().playLabel())
        assertEquals(null, film().resumesAt(null))
    }

    @Test
    fun `its own progress resumes`() {
        assertEquals("Resume from 7:21", film(position = 441_000).playLabel(elsewhereMs = 1_537_000))
    }

    @Test
    fun `another server's progress resumes this copy there`() {
        assertEquals("Resume from 25:37", film().playLabel(elsewhereMs = 1_537_000))
        assertEquals(1_537_000L, film(position = 441_000, watched = true).resumesAt(1_537_000))
    }
}
