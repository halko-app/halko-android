// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.ChannelPref

class ChannelManagerTest {
    @Test
    fun `number parsing`() {
        assertEquals(ChannelManagerViewModel.Companion.Number(null), ChannelManagerViewModel.parseNumber("  "))
        assertEquals(ChannelManagerViewModel.Companion.Number(101), ChannelManagerViewModel.parseNumber(" 101 "))
        assertNull(ChannelManagerViewModel.parseNumber("0"))
        assertNull(ChannelManagerViewModel.parseNumber("abc"))
        assertNull(ChannelManagerViewModel.parseNumber("100000"))
    }

    @Test
    fun `group summary`() {
        assertEquals("1 channel", ChannelManagerViewModel.groupSummary(ManagedGroup(SourceId("p"), "g", "News", 1, 0)))
        assertEquals("12 channels · 3 hidden", ChannelManagerViewModel.groupSummary(ManagedGroup(SourceId("p"), "g", "News", 12, 3)))
    }

    @Test
    fun `reset summary lists what changed`() {
        assertEquals("No changes", ChannelManagerViewModel.resetSummary(ChannelPref("BBC One", 101, "BBC One", 101, false)))
        assertEquals(
            "Renamed, renumbered, hidden",
            ChannelManagerViewModel.resetSummary(ChannelPref("BBC One", 101, "BBC 1", 1, true)),
        )
    }
}
