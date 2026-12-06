// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class AddServerTest {
    @Test
    fun `adding a server offers every type in one list, Plex and Silo first`() {
        val choices = serverTypeChoices(listOf("jellyfin" to "Jellyfin server", "emby" to "Emby server"))
        assertEquals(listOf("Plex account", "Silo server", "Jellyfin server", "Emby server"), choices.map { it.second })
        assertEquals("jellyfin", choices[2].first)
    }
}
