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

class CatalogMergeTest {
    private fun film(source: String) = MediaItem(MediaRef(SourceId(source), "1"), MediaType.MOVIE, "Film", externalIds = ExternalIds(imdb = "tt1"))

    @Test
    fun `the primary copy comes from the highest-priority server`() {
        val merged = CatalogManager.merge(listOf(film("b"), film("a"), film("c")), listOf(SourceId("a"), SourceId("b")))
        assertEquals(listOf("a", "b", "c"), merged.single().copies.map { it.ref.source.value })
        assertEquals("a", merged.single().primary.ref.source.value)
    }

    @Test
    fun `without a priority the copies keep their order`() {
        assertEquals("b", CatalogManager.merge(listOf(film("b"), film("a"))).single().primary.ref.source.value)
    }
}
