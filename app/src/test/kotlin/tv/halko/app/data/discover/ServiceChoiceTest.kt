// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.discover.StreamingService

class ServiceChoiceTest {
    private val services = listOf(8, 337, 9, 350).map { StreamingService(it, "S$it", null) }

    private fun shown(choices: List<ServiceChoice>) = choices.filter { it.shown }.map { it.service.id }

    @Test
    fun nothingSavedShowsTheRegionsTopServices() {
        val choices = applyServiceChoice(services, null, defaultShown = 2)
        assertEquals(listOf(8, 337, 9, 350), choices.map { it.service.id })
        assertEquals(listOf(8, 337), shown(choices))
    }

    @Test
    fun savedOrderAndHiddenServicesAreKept() {
        val choices = applyServiceChoice(services, "9,!8,350", defaultShown = 2)
        assertEquals(listOf(9, 8, 350, 337), choices.map { it.service.id })
        assertEquals(listOf(9, 350), shown(choices))
    }

    @Test
    fun servicesNoLongerAvailableAreDroppedAndDuplicatesIgnored() {
        val choices = applyServiceChoice(services, "999,8,8,junk", defaultShown = 2)
        assertEquals(listOf(8, 337, 9, 350), choices.map { it.service.id })
        assertEquals(listOf(8), shown(choices))
    }

    @Test
    fun encodingRoundTrips() {
        val choices = applyServiceChoice(services, "9,!8,350,!337", defaultShown = 2)
        assertEquals("9,!8,350,!337", encodeServiceChoice(choices))
        assertEquals(choices, applyServiceChoice(services, encodeServiceChoice(choices), defaultShown = 2))
    }

    @Test
    fun featuredServicesShowByDefault() {
        val featured = services.mapIndexed { i, s -> s.copy(featured = i == 1 || i == 3) }
        assertEquals(listOf(337, 350), shown(applyServiceChoice(featured, null, defaultShown = 1)))
    }

    @Test
    fun newlyListedServicesJoinShownOnlyWhenFeatured() {
        val featured = services.mapIndexed { i, s -> s.copy(featured = i == 3) }
        // Saved before 9 and 350 were listed: both join at the end, and only the featured 350 shows.
        val choices = applyServiceChoice(featured, "8,!337", defaultShown = 1)
        assertEquals(listOf(8, 337, 9, 350), choices.map { it.service.id })
        assertEquals(listOf(8, 350), shown(choices))
    }
}
