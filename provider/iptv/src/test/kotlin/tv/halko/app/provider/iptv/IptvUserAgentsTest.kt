// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvUserAgentsTest {

    @Test
    fun `Halko identifies itself unless told otherwise`() {
        assertEquals("Halko/1.0", IptvUserAgents.DEFAULT)
        assertEquals("Halko", IptvUserAgents.labelFor(IptvUserAgents.DEFAULT))
        assertEquals(listOf("Halko"), IptvUserAgents.PRESETS.map { it.label })
    }

    @Test
    fun playlistOverrideWinsOverSettings() {
        assertEquals("MyBox/1.0", IptvUserAgents.resolve("  MyBox/1.0 ", "Example/3.0 (Android)"))
    }

    @Test
    fun blankValuesFallBack() {
        assertEquals("Example/3.0 (Android)", IptvUserAgents.resolve("  ", "Example/3.0 (Android)"))
        assertEquals(IptvUserAgents.DEFAULT, IptvUserAgents.resolve(null, " "))
    }

    @Test
    fun customStringsHaveNoPresetLabel() {
        assertNull(IptvUserAgents.labelFor("Something/2.0"))
    }

    @Test
    fun `sanitize keeps printable ascii and rejects header injection`() {
        assertEquals("Example/3.0 (Android)", IptvUserAgents.sanitize("  Example/3.0 (Android) "))
        assertNull(IptvUserAgents.sanitize("Agent\r\nX-Evil: 1"))
        assertNull(IptvUserAgents.sanitize("Agent\u00e9"))
        assertNull(IptvUserAgents.sanitize("   "))
        assertNull(IptvUserAgents.sanitize("a".repeat(IptvUserAgents.MAX_LENGTH + 1)))
    }
}
