// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.settings.PhoneBar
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
    fun `the phone bar drops Live TV the same way`() {
        assertEquals(MobileNav - TopLevel.LIVE_TV, mobileNavItems(liveTv = false, services = true))
        assertEquals(MobileNav, mobileNavItems(liveTv = true, services = true))
        assertEquals(MobileNav, mobileNavItems(liveTv = false, services = true, current = TopLevel.LIVE_TV))
    }

    @Test
    fun `the phone bar shows Services only when it is set up, and stays while it is open`() {
        assertEquals(MobileNav - TopLevel.SERVICES, mobileNavItems(liveTv = true, services = false))
        assertEquals(MobileNav, mobileNavItems(liveTv = true, services = false, current = TopLevel.SERVICES))
        assertEquals(listOf(TopLevel.HOME, TopLevel.DISCOVER, TopLevel.LIBRARY), mobileNavItems(liveTv = false, services = false))
    }

    @Test
    fun `the phone bar holds five at most and Settings is not on it`() {
        assertEquals(true, mobileNavItems(liveTv = true, services = true).size <= 5)
        assertEquals(false, TopLevel.MORE in MobileNav)
        assertEquals(false, TopLevel.SETTINGS in MobileNav)
    }

    private val bar = PhoneBar(order = listOf("library", "services", "discover", "livetv"), hidden = setOf("services", "livetv"))

    @Test
    fun `the phone bar follows its arrangement, with Home first`() {
        assertEquals(listOf(TopLevel.HOME, TopLevel.LIBRARY, TopLevel.DISCOVER), mobileNavItems(liveTv = true, services = true, bar = bar))
    }

    @Test
    fun `a place off the bar is on it while it is open, and in Library once it is set up`() {
        assertEquals(
            listOf(TopLevel.HOME, TopLevel.LIBRARY, TopLevel.SERVICES, TopLevel.DISCOVER),
            mobileNavItems(liveTv = true, services = true, current = TopLevel.SERVICES, bar = bar),
        )
        assertEquals(listOf(TopLevel.SERVICES, TopLevel.LIVE_TV), offMobileNav(liveTv = true, services = true, bar = bar))
        assertEquals(listOf(TopLevel.SERVICES), offMobileNav(liveTv = false, services = true, bar = bar))
        assertEquals(emptyList<TopLevel>(), offMobileNav(liveTv = false, services = false, bar = PhoneBar()))
    }

    @Test
    fun `Library can't be taken off the bar`() {
        val bar = PhoneBar(hidden = MobileNavPlaces.toSet())
        assertEquals(listOf(TopLevel.HOME, TopLevel.LIBRARY), mobileNavItems(liveTv = true, services = true, bar = bar))
        assertEquals(listOf(TopLevel.DISCOVER, TopLevel.LIVE_TV, TopLevel.SERVICES), offMobileNav(liveTv = true, services = true, bar = bar))
    }
}
