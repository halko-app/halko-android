// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.data.lists.ListOrigin
import tv.halko.app.data.lists.ListSource
import tv.halko.app.data.lists.OnlineList
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.data.settings.HomeRowType
import tv.halko.app.ui.common.Integration

class HomeRowEntriesTest {
    private val layout = HomeLayout(rows = listOf(
        HomeRowPref(HomeRowType.WATCHLIST),
        HomeRowPref(HomeRowType.ONLINE_LIST, list = "trakt:x"),
        HomeRowPref(HomeRowType.ONLINE_LIST, list = "upload:y"),
    ))
    private val online = listOf(
        OnlineList("trakt:x", "Anticipated", ListSource.TRAKT, "x", ListOrigin.SUGGESTED),
        OnlineList("upload:y", "My watchlist", ListSource.LETTERBOXD_FILE, "y", ListOrigin.UPLOAD),
    )

    @Test
    fun `an online list's row shows its service's logo instead of naming the service`() {
        val entries = homeRowEntries(layout, emptyList(), online)
        assertEquals(Integration.TRAKT, entries[1].logo)
        assertEquals("Online list", entries[1].detail)
        assertEquals(Integration.LETTERBOXD, entries[2].logo)
        assertEquals("Uploaded list", entries[2].detail)
        assertNull(entries[0].logo)
    }

    @Test
    fun `Trending now says what it needs when it has nothing to draw on`() {
        val only = HomeLayout(rows = listOf(HomeRowPref(HomeRowType.TRENDING)))
        assertEquals("This week's trending films and shows that your servers have", homeRowEntries(only, emptyList()).single().detail)
        assertEquals(
            "Needs a TMDB key or Trakt. Set one up in Settings › Discover & requests or Watch history sync",
            homeRowEntries(only, emptyList(), trendingAvailable = false).single().detail,
        )
    }
}
