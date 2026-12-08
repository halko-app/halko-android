// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.discover.StreamingService
import tv.halko.app.ui.discover.serviceUseValue
import tv.halko.app.ui.discover.splitServices

class ServiceUsesTest {
    private val netflix = StreamingService(8, "Netflix", null)
    private val disney = StreamingService(337, "Disney Plus", null)

    @Test
    fun everythingIsOnByDefault() {
        val uses = ServiceUses()
        assertTrue(uses.onTitles(8))
        assertTrue(uses.inRows(8))
    }

    @Test
    fun titlePagesAndRowsAreSwitchedApart() {
        val uses = ServiceUses().withTitles(8, on = false)
        assertFalse(uses.onTitles(8))
        assertTrue(uses.inRows(8))
        assertTrue(uses.onTitles(337))
        val back = uses.withTitles(8, on = true)
        assertTrue(back.onTitles(8))
    }

    @Test
    fun theSwitchForAllServicesWins() {
        val uses = ServiceUses(rows = false)
        assertFalse(uses.inRows(8))
        assertTrue(uses.onTitles(8))
    }

    @Test
    fun aServiceWithoutARowIsAmongTheOthers() {
        val choices = listOf(ServiceChoice(netflix, shown = true), ServiceChoice(disney, shown = true))
        val split = splitServices(choices, ServiceUses().withRows(337, on = false)::inRows)
        assertEquals(listOf(netflix), split.mine)
        assertTrue(disney in split.more)
    }

    @Test
    fun eachServiceSaysWhereItShows() {
        assertEquals("Title pages and a row", serviceUseValue(titles = true, rows = true))
        assertEquals("Title pages only", serviceUseValue(titles = true, rows = false))
        assertEquals("A row only", serviceUseValue(titles = false, rows = true))
        assertEquals("Off", serviceUseValue(titles = false, rows = false))
    }
}
