// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverHomeRowsTest {
    private val general = listOf("Trending this week", "Popular movies", "Popular TV", "Coming soon").map { DiscoverRow(it, emptyList()) }
    private val perService = listOf("Popular on A", "Popular on B").map { DiscoverRow(it, emptyList()) }

    @Test
    fun serviceRowsFollowTheFirstRow() {
        assertEquals(
            listOf("Trending this week", "Popular on A", "Popular on B", "Popular movies", "Popular TV", "Coming soon"),
            homeRows(general, perService).map { it.title },
        )
    }

    @Test
    fun withoutServiceRowsDiscoverKeepsItsOwnRows() {
        assertEquals(general, homeRows(general, emptyList()))
    }
}
