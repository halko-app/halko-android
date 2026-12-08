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
                TopLevel.SEARCH, TopLevel.HOME, TopLevel.DISCOVER, TopLevel.LIVE_TV, TopLevel.SERVICES, TopLevel.MOVIES,
                TopLevel.SHOWS, TopLevel.KIDS, TopLevel.SPORT, TopLevel.SETTINGS,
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

    @Test
    fun `Live TV leaves the rail when there are no playlists`() {
        assertEquals(TvNav - TopLevel.LIVE_TV, railItems(emptyList(), liveTv = false))
        assertEquals(TvNav, railItems(emptyList(), liveTv = true))
    }

    @Test
    fun `Live TV stays while its own screen is open`() {
        assertEquals(TvNav, railItems(emptyList(), current = TopLevel.LIVE_TV, liveTv = false))
    }

    @Test
    fun `Services sits after Live TV`() {
        val rail = railItems(emptyList())
        assertEquals(rail.indexOf(TopLevel.LIVE_TV) + 1, rail.indexOf(TopLevel.SERVICES))
    }

    @Test
    fun `Services leaves the rail without a TMDB key or a chosen service`() {
        assertEquals(TvNav - TopLevel.SERVICES, railItems(emptyList(), services = false))
        assertEquals(TvNav - TopLevel.SERVICES - TopLevel.LIVE_TV, railItems(emptyList(), liveTv = false, services = false))
    }

    @Test
    fun `Services stays while its own screen is open`() {
        assertEquals(TvNav, railItems(emptyList(), current = TopLevel.SERVICES, services = false))
    }

    @Test
    fun `the phone bar has no Services`() {
        assertEquals(false, TopLevel.SERVICES in MobileNav)
    }

    @Test
    fun `the phone bar drops Live TV the same way`() {
        assertEquals(MobileNav - TopLevel.LIVE_TV, mobileNavItems(liveTv = false))
        assertEquals(MobileNav, mobileNavItems(liveTv = true))
        assertEquals(MobileNav, mobileNavItems(liveTv = false, current = TopLevel.LIVE_TV))
    }
}
