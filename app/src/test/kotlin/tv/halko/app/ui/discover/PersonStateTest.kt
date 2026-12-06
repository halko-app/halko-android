// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.PersonDetail

class PersonStateTest {
    private fun title(id: Long, type: MediaType = MediaType.MOVIE) = DiscoverTitle(id, type, "t$id", null, null, "p", null, null)

    @Test
    fun titlesOnYourServerAreSplitOutInOrder() {
        val credits = listOf(title(1), title(2), title(3, MediaType.SHOW), title(4))
        val person = PersonDetail(9, "Someone", null, null, null, credits)
        val state = PersonState.Ready(
            person,
            local = mapOf("SHOW:3" to MediaRef(SourceId("plex"), "a"), "MOVIE:1" to MediaRef(SourceId("plex"), "b")),
        )
        assertEquals(listOf(1L, 3L), state.onServer.map { it.tmdbId })
        assertEquals(listOf(2L, 4L), state.elsewhere.map { it.tmdbId })
    }
}
