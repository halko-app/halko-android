// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneBarTest {
    private val usual = listOf("discover", "livetv", "services", "library")

    @Test
    fun `nothing saved is the usual order with nothing hidden`() {
        assertEquals(PhoneBar(), PhoneBar.decode(null))
        assertEquals(usual, PhoneBar.decode("").arranged(usual))
    }

    @Test
    fun `an arrangement comes back as it was saved`() {
        val bar = PhoneBar().ordered(listOf("library") + (usual - "library"), usual).toggled("livetv")
        assertEquals("library,discover,!livetv,services", bar.encode(usual))
        assertEquals(bar, PhoneBar.decode(bar.encode(usual)))
        assertEquals(emptySet<String>(), bar.toggled("livetv").hidden)
    }

    @Test
    fun `moving stays within the list`() {
        assertEquals(listOf("livetv", "services", "library", "discover"), PhoneBar().ordered(listOf("livetv", "services", "library", "discover"), usual).arranged(usual))
        assertEquals(usual, PhoneBar().ordered(usual, usual).arranged(usual))
        assertEquals(usual, PhoneBar().ordered(listOf("elsewhere"), usual).arranged(usual))
    }

    @Test
    fun `a place from a later version follows the one before it, and one that has gone is left out`() {
        assertEquals(listOf("library", "discover", "livetv", "services"), PhoneBar.decode("library,gone,discover,services").arranged(usual))
        assertEquals(usual, PhoneBar.decode("livetv,services,library").arranged(usual))
        assertEquals(usual, PhoneBar.decode("discover,discover,livetv, services ,library").arranged(usual))
    }
}
