// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class OwnedCopiesTest {
    private fun copy(source: String, id: String, tmdb: Long?) =
        MediaItem(MediaRef(SourceId(source), id), MediaType.MOVIE, "Film $id", externalIds = ExternalIds(tmdb = tmdb))

    private val priority = listOf(SourceId("den"), SourceId("box"))

    @Test
    fun `each wanted title is matched to the highest-priority server's copy`() {
        val owned = CatalogManager.ownedCopies(
            listOf(copy("box", "b1", 10), copy("den", "d1", 10), copy("box", "b2", 20)),
            wanted = listOf(10L, 20L),
            priority = priority,
        )
        assertEquals(mapOf(10L to MediaRef(SourceId("den"), "d1"), 20L to MediaRef(SourceId("box"), "b2")), owned)
    }

    @Test
    fun `a server missing from the priority list comes last`() {
        val owned = CatalogManager.ownedCopies(listOf(copy("new", "n1", 10), copy("box", "b1", 10)), listOf(10L), priority)
        assertEquals(MediaRef(SourceId("box"), "b1"), owned[10L])
    }

    @Test
    fun `titles not asked about and copies without a TMDB id are left out`() {
        val owned = CatalogManager.ownedCopies(listOf(copy("den", "d1", 30), copy("den", "d2", null)), listOf(10L), priority)
        assertEquals(emptyMap<Long, MediaRef>(), owned)
    }
}
