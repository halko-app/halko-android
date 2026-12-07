// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.ui.home.HomeViewModel.Companion.featuredStillPending

class FeaturedPendingTest {
    @Test
    fun `waits for the featured titles while the libraries' placements are unknown`() {
        // A full pass before the placements are read has no featured title yet: Home must not focus a card meanwhile.
        assertTrue(featuredStillPending(featuredOn = true, light = false, placementsKnown = false))
    }

    @Test
    fun `stops waiting once the placements are known`() {
        assertFalse(featuredStillPending(featuredOn = true, light = false, placementsKnown = true))
    }

    @Test
    fun `never waits when the featured title is off or Home is kept light`() {
        assertFalse(featuredStillPending(featuredOn = false, light = false, placementsKnown = false))
        assertFalse(featuredStillPending(featuredOn = true, light = true, placementsKnown = false))
    }
}
