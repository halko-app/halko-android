// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class GroupItemKeyTest {
    private fun episode(id: String) = MediaItem(MediaRef(SourceId("den"), id), MediaType.EPISODE, id)

    @Test
    fun `a playlist holding one title twice gives each entry its own key`() {
        val items = listOf(episode("a"), episode("b"), episode("a"))
        val keys = items.mapIndexed { i, item -> groupItemKey(i, item) }
        assertEquals(items.size, keys.toSet().size)
    }
}
