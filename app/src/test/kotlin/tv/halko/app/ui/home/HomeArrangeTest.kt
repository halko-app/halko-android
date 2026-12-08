// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.HomeContent
import tv.halko.app.data.HomeRow
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowType

class HomeArrangeTest {
    private val film = MediaItem(MediaRef(SourceId("p"), "1"), MediaType.MOVIE, "Film")
    private val content = HomeContent(
        rows = listOf(
            HomeRow(HomeRow.Kind.CONTINUE_WATCHING, listOf(film)),
            HomeRow(HomeRow.Kind.WATCHLIST, listOf(film)),
            HomeRow(HomeRow.Kind.RECENTLY_ADDED, listOf(film), "Recently added in Movies", "recent:movies"),
            HomeRow(HomeRow.Kind.RECENTLY_ADDED, listOf(film), "Recently added in TV", "recent:tv"),
        ),
        failedSources = emptySet(),
    )
    private val onNow = listOf(OnNowCard(Channel(SourceId("iptv"), "c", 1, "News"), null))

    @Test
    fun `rows follow the chosen order and skip hidden ones`() {
        val layout = HomeLayout().moved(HomeRowType.RECENTLY_ADDED, -10).toggled(HomeRowType.RECENTLY_ADDED).toggled(HomeRowType.WATCHLIST)
        val keys = HomeViewModel.arrange(content, layout, onNow).sections.map { it.key }
        assertEquals(listOf("recent:movies", "recent:tv", "CONTINUE_WATCHING", "on-now"), keys)
    }

    @Test
    fun `a row of collections is shown although it has no titles`() {
        val group = MediaGroup(MediaRef(SourceId("p"), "c"), MediaGroup.Kind.COLLECTION, "Space")
        val rows = listOf(HomeRow(HomeRow.Kind.SERVER, emptyList(), "Franchises", "p/b", listOf(group)))
        // The servers' own rows are off until chosen.
        assertTrue(HomeViewModel.arrange(HomeContent(rows, emptySet()), HomeLayout(), emptyList()).sections.isEmpty())
        val arranged = HomeViewModel.arrange(HomeContent(rows, emptySet()), HomeLayout().toggled(HomeRowType.SERVER_ROWS), emptyList())
        assertEquals(listOf("p/b"), arranged.sections.map { it.key })
    }

    @Test
    fun `featured can be switched off and empty live rows are skipped`() {
        val arranged = HomeViewModel.arrange(content, HomeLayout(featured = false), emptyList(), featured = listOf(film))
        assertTrue(arranged.featured.isEmpty())
        assertTrue(arranged.sections.none { it is HomeSection.OnNow })
    }

    @Test
    fun `online list rows go where the layout puts them`() {
        val layout = HomeLayout().withLists(emptyList(), listOf("a"))
        val row = HomeRow(HomeRow.Kind.ONLINE, listOf(film), "Top rated films", "online:a")
        val keys = HomeViewModel.arrange(content, layout, emptyList(), online = listOf(row)).sections.map { it.key }
        assertEquals(listOf("CONTINUE_WATCHING", "WATCHLIST", "online:a"), keys.take(3))
    }

    private fun films(count: Int) = (1..count).map { MediaItem(MediaRef(SourceId("p"), "t$it"), MediaType.MOVIE, "Film $it") }

    @Test
    fun `trending needs six titles you have`() {
        assertEquals(null, HomeViewModel.trendingRow(films(5), discover = true))
        val row = HomeViewModel.trendingRow(films(6), discover = true)!!
        assertEquals(HomeRow.Kind.TRENDING, row.kind)
        assertEquals("Trending now", row.title)
        assertEquals(HomeRow.End.DISCOVER, row.end)
        assertEquals(null, HomeViewModel.trendingRow(films(6), discover = false)!!.end)
        assertEquals(50, HomeViewModel.trendingRow(films(80), discover = true)!!.items.size)
    }

    @Test
    fun `trending takes its place and replaces a server row of the same name`() {
        val theirs = HomeRow(HomeRow.Kind.SERVER, listOf(film), "Trending Now", "p/hub")
        val withServer = HomeContent(content.rows + theirs, emptySet())
        val trending = HomeViewModel.trendingRow(films(6), discover = false)
        val serverRowsOn = HomeLayout().toggled(HomeRowType.SERVER_ROWS)
        val keys = HomeViewModel.arrange(withServer, serverRowsOn, onNow, trending = trending).sections.map { it.key }
        assertEquals(listOf("CONTINUE_WATCHING", "WATCHLIST", "on-now", "TRENDING"), keys)
        // Hidden, or with too few titles, the server's row is left as it is.
        val hidden = HomeViewModel.arrange(withServer, serverRowsOn.toggled(HomeRowType.TRENDING), onNow, trending = trending).sections.map { it.key }
        assertTrue("p/hub" in hidden && "TRENDING" !in hidden)
        assertTrue("p/hub" in HomeViewModel.arrange(withServer, serverRowsOn, onNow).sections.map { it.key })
    }
}
