// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

/** Each server's options button has a label of its own, so a screen reader can tell servers with the same name apart. */
class ServerOptionsLabelTest {
    private val servers = listOf("Den" to "Plex", "Media box" to "Jellyfin", "Den" to "Emby", "Den" to "Plex")

    @Test
    fun `a name used once is enough`() {
        assertEquals("Options for Media box", serverOptionsLabel(servers, 1))
    }

    @Test
    fun `a repeated name adds the kind and the priority`() {
        assertEquals(
            listOf("Options for Den (Plex, priority 1)", "Options for Den (Emby, priority 3)", "Options for Den (Plex, priority 4)"),
            listOf(0, 2, 3).map { serverOptionsLabel(servers, it) },
        )
    }
}
