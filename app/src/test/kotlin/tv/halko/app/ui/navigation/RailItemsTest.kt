// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.sections.RailSection

class RailItemsTest {
    @Test
    fun `sections sit below TV Shows in rail order, Settings last`() {
        assertEquals(
            listOf(
                TopLevel.SEARCH, TopLevel.HOME, TopLevel.DISCOVER, TopLevel.LIVE_TV, TopLevel.MOVIES, TopLevel.SHOWS,
                TopLevel.KIDS, TopLevel.SPORT, TopLevel.SETTINGS,
            ),
            railItems(listOf(RailSection.SPORT, RailSection.KIDS)),
        )
    }

    @Test
    fun `without sections the rail is as before`() {
        assertEquals(TvNav, railItems(emptyList()))
    }

    @Test
    fun `each section has its own route and back`() {
        RailSection.entries.forEach { s ->
            val item = TopLevel.forSection(s)
            assertEquals("section/${s.code}", item.route)
            assertEquals(s, item.section)
            assertEquals(s.label, item.label)
        }
    }

    @Test
    fun `the section on screen stays in the rail while it's open`() {
        assertEquals(TvNav.dropLast(1) + TopLevel.KIDS + TopLevel.SETTINGS, railItems(emptyList(), current = TopLevel.KIDS))
        assertEquals(TvNav, railItems(emptyList(), current = TopLevel.MOVIES))
    }
}
