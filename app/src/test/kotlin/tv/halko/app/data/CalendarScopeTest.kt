// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class CalendarScopeTest {
    private fun ref(id: String) = MediaRef(SourceId("s"), id)
    private fun show(id: String, title: String) = MediaItem(ref(id), MediaType.SHOW, title)
    private fun episode(id: String, show: String?, showTitle: String) =
        CalendarEntry(MediaItem(ref(id), MediaType.EPISODE, "Ep", showTitle = showTitle, showRef = show?.let(::ref)), "2026-12-06")

    @Test
    fun `a section's calendar keeps only its own shows`() {
        val nba = show("nba", "NBA")
        val entries = listOf(
            episode("e1", "nba", "NBA"),
            episode("e2", "fallout", "Fallout"),
            // No show reference: matched by the show's name.
            episode("e3", null, "nba"),
            // TMDB airings use the show itself.
            CalendarEntry(nba.copy(seasonNumber = 2, episodeNumber = 1), "2026-12-07"),
        )
        assertEquals(listOf("e1", "e3", "nba"), CalendarScope.within(entries, listOf(nba)).map { it.item.ref.itemId })
    }
}
