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
        val arranged = HomeViewModel.arrange(HomeContent(rows, emptySet()), HomeLayout(), emptyList())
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
        assertEquals(listOf("CONTINUE_WATCHING", "online:a", "WATCHLIST"), keys.take(3))
    }
}
