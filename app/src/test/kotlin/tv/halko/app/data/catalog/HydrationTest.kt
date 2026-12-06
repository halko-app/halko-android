// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class HydrationTest {
    private fun film(id: String) = MediaItem(MediaRef(SourceId("a"), id), MediaType.MOVIE, id, artwork = Artwork(poster = "p"))

    @Test
    fun fillsOverviewAndBackdropInTheSameOrder() {
        val items = listOf(film("1"), film("2"))
        val filled = Hydration.fill(items, mapOf(items[1].ref to Hydration.Details("About two", "b2")))
        assertSame(items[0], filled[0])
        assertEquals("About two", filled[1].overview)
        assertEquals(Artwork(poster = "p", backdrop = "b2"), filled[1].artwork)
    }
}
