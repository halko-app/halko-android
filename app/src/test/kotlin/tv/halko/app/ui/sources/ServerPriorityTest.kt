// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.Integration

class ServerPriorityTest {
    @Test
    fun `servers are labelled Priority 1, 2 and so on in order`() {
        val entries = serverPriorityEntries(listOf(
            SourceConfig(SourceId("b"), "plex", "Den", emptyMap()),
            SourceConfig(SourceId("a"), "jellyfin", "Loft", emptyMap()),
        ))
        assertEquals(listOf("b", "a"), entries.map { it.key })
        assertEquals(listOf("Priority 1", "Priority 2"), entries.map { it.detail })
        assertEquals(Integration.PLEX, entries[0].logo)
        assertEquals(false, entries.any { it.hidden })
    }
}
