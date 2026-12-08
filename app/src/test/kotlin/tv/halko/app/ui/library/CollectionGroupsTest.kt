// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId

class CollectionGroupsTest {
    private fun group(source: String, id: String, title: String, library: String? = null) =
        MediaGroup(MediaRef(SourceId(source), id), MediaGroup.Kind.COLLECTION, title, library = library)

    @Test
    fun `a collection returned by two libraries of one server is listed once`() {
        val groups = listOf(
            group("den", "c1", "Heist films", library = "films"),
            group("den", "c2", "Alpha"),
            group("den", "c1", "Heist films", library = "films-4k"),
        )
        val shown = collectionGroups(groups)
        assertEquals(listOf("c2", "c1"), shown.map { it.ref.itemId })
        assertEquals("films", shown.last().library)
    }

    @Test
    fun `the same id on two servers is two collections`() {
        val shown = collectionGroups(listOf(group("den", "c1", "B"), group("media-box", "c1", "A")))
        assertEquals(listOf("media-box", "den"), shown.map { it.ref.source.value })
    }
}
