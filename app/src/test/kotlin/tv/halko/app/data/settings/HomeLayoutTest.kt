// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HomeLayoutTest {

    @Test
    fun `order and hidden rows survive a round trip`() {
        val layout = HomeLayout().moved(HomeRowType.RECOMMENDED, -10).toggled(HomeRowType.ON_NOW)
        val decoded = HomeLayout.decode(HomeLayout.encode(layout.rows))
        assertEquals(layout.rows, decoded)
        assertEquals(HomeRowType.RECOMMENDED, decoded.first().type)
        assertFalse(decoded.first { it.type == HomeRowType.ON_NOW }.shown)
    }

    @Test
    fun `unknown names are dropped and new row types are added at the end`() {
        val decoded = HomeLayout.decode("WATCHLIST,!SOMETHING_OLD,CONTINUE_WATCHING")
        assertEquals(HomeRowType.WATCHLIST, decoded[0].type)
        assertEquals(HomeRowType.CONTINUE_WATCHING, decoded[1].type)
        assertEquals((HomeRowType.entries - HomeRowType.SMART_LIST - HomeRowType.ONLINE_LIST).toSet(), decoded.map { it.type }.toSet())
    }

    @Test
    fun `moving stops at either end`() {
        val first = HomeLayout.DEFAULT_ROWS.first().type
        assertEquals(HomeLayout(), HomeLayout().moved(first, -1))
        val moved = HomeLayout().moved(first, 99)
        assertEquals(first, moved.rows.last().type)
    }

    @Test
    fun `hidden rows are left out of the shown list`() {
        val layout = HomeLayout().toggled(HomeRowType.WATCHLIST)
        assertFalse(HomeRowType.WATCHLIST in layout.shownRows)
    }

    @Test
    fun `recently added rows are off until chosen`() {
        assertFalse(HomeRowType.RECENTLY_ADDED in HomeLayout().shownRows)
        assertFalse(HomeRowType.RECENTLY_ADDED in HomeLayout(rows = HomeLayout.decode(null)).shownRows)
        // Layouts saved while the rows were on by default drop them, keeping their place.
        val old = HomeLayout.decode("RECENTLY_ADDED,CONTINUE_WATCHING")
        assertEquals(HomeRowType.RECENTLY_ADDED, old.first().type)
        assertFalse(old.first().shown)
    }

    @Test
    fun `choosing recently added rows is remembered`() {
        val chosen = HomeLayout().toggled(HomeRowType.RECENTLY_ADDED)
        val decoded = HomeLayout.decode(HomeLayout.encode(chosen.rows))
        assertEquals(chosen.rows, decoded)
    }

    @Test
    fun `each smart list is its own row, new ones after Recommended`() {
        val layout = HomeLayout().withLists(listOf("x", "y"))
        assertEquals(listOf("RECOMMENDED", "list:x", "list:y", "SERVER_ROWS"), layout.rows.map { it.key }.dropWhile { it != "RECOMMENDED" }.take(4))
        val moved = layout.moved("list:y", 99).toggled("list:x")
        val back = HomeLayout(rows = HomeLayout.decode(HomeLayout.encode(moved.rows))).withLists(listOf("x", "y"))
        assertEquals(moved.rows, back.rows)
        // A deleted list's row goes; the others stay where they were.
        assertEquals(moved.rows.filter { it.key != "list:x" }, back.withLists(listOf("y")).rows)
    }

    @Test
    fun `online lists are rows of their own after the smart lists`() {
        val layout = HomeLayout().withLists(listOf("x"), listOf("tmdb:movie/top_rated"))
        assertEquals(listOf("RECOMMENDED", "list:x", "online:tmdb:movie/top_rated", "SERVER_ROWS"), layout.rows.map { it.key }.dropWhile { it != "RECOMMENDED" }.take(4))
        assertEquals(HomeRowType.ONLINE_LIST, layout.rows.first { it.key == "online:tmdb:movie/top_rated" }.type)
    }

    @Test
    fun `online rows encode and decode`() {
        val layout = HomeLayout().withLists(emptyList(), listOf("a", "upload:1f")).toggled("online:a")
        val decoded = HomeLayout.decode(HomeLayout.encode(layout.rows))
        assertEquals(layout.rows, decoded)
        assertFalse(decoded.first { it.key == "online:a" }.shown)
    }

    @Test
    fun `an online row keeps its place when switched off and on again`() {
        val saved = HomeLayout().withLists(emptyList(), listOf("a")).moved("online:a", -99).rows
        assertEquals(listOf("online:a", "CONTINUE_WATCHING"), saved.take(2).map { it.key })
        // Switched off: Home no longer shows it, and a change made meanwhile is saved without losing its slot.
        val shown = HomeLayout(rows = saved).withLists(emptyList(), emptyList())
        assertFalse(shown.rows.any { it.key == "online:a" })
        val toSave = shown.toggled(HomeRowType.ON_NOW).keepingAbsentLists(saved)
        // Switched on again: back where it was.
        val back = HomeLayout(rows = HomeLayout.decode(HomeLayout.encode(toSave))).withLists(emptyList(), listOf("a"))
        assertEquals(listOf("online:a", "CONTINUE_WATCHING"), back.rows.take(2).map { it.key })
        assertFalse(back.rows.first { it.type == HomeRowType.ON_NOW }.shown)
    }

    @Test
    fun `a deleted smart list is not kept`() {
        val saved = HomeLayout().withLists(listOf("x"), emptyList()).rows
        val toSave = HomeLayout(rows = saved).withLists(emptyList(), emptyList()).keepingAbsentLists(saved)
        assertFalse(toSave.any { it.key == "list:x" })
    }

    @Test
    fun `switching lists on and off keeps their order although the layout was never saved`() {
        var saved = HomeLayout.decode(null)
        fun change(online: List<String>) { saved = HomeLayout.savedAfterListsChange(saved, emptyList(), online) }
        change(listOf("a"))
        change(listOf("a", "b"))
        change(listOf("a", "b", "c"))
        change(listOf("a", "c"))
        change(listOf("a", "c", "b"))
        val shown = HomeLayout(rows = saved).withLists(emptyList(), listOf("a", "c", "b"))
        assertEquals(listOf("online:a", "online:b", "online:c"), shown.rows.filter { it.type == HomeRowType.ONLINE_LIST }.map { it.key })
    }

    @Test
    fun `reordering by keys puts rows in that order and keeps rows it doesn't name after them`() {
        val layout = HomeLayout(rows = listOf(
            HomeRowPref(HomeRowType.CONTINUE_WATCHING),
            HomeRowPref(HomeRowType.WATCHLIST),
            HomeRowPref(HomeRowType.ONLINE_LIST, list = "a"),
            HomeRowPref(HomeRowType.ON_NOW, shown = false),
        ))
        val next = layout.reordered(listOf("online:a", "ON_NOW", "nothing:here", "CONTINUE_WATCHING", "ON_NOW"))
        assertEquals(listOf("online:a", "ON_NOW", "CONTINUE_WATCHING", "WATCHLIST"), next.rows.map { it.key })
        assertFalse(next.rows.first { it.key == "ON_NOW" }.shown)
    }

    @Test
    fun `showing a row sets it rather than flipping it`() {
        val layout = HomeLayout().withShown("WATCHLIST", false).withShown("WATCHLIST", false)
        assertFalse(layout.rows.first { it.key == "WATCHLIST" }.shown)
        assertEquals(true, layout.withShown("WATCHLIST", true).rows.first { it.key == "WATCHLIST" }.shown)
        assertEquals(layout, layout.withShown("nothing", true))
    }

    private fun keys(value: String?) = HomeLayout.decode(value).map { it.key }

    /** The order every home had until it was arranged, as betas 1 to 4 saved it. */
    private val earlierDefault = "CONTINUE_WATCHING,WATCHLIST,RECOMMENDED,ON_NOW,!LIBRARY_ADDED,FAVOURITES,FOR_YOU,SERVER_ROWS"

    @Test
    fun `the default order puts what you were watching first`() {
        assertEquals(
            listOf("CONTINUE_WATCHING", "WATCHLIST", "ON_NOW", "COMING_SOON", "TRENDING", "RECOMMENDED", "SERVER_ROWS", "FAVOURITES", "RECENTLY_ADDED"),
            HomeLayout.DEFAULT_ROWS.map { it.key },
        )
    }

    @Test
    fun `a home that was never arranged gets the new order and keeps what it hid`() {
        val saved = earlierDefault.replace("WATCHLIST", "!WATCHLIST")
        val upgraded = HomeLayout.decode(HomeLayout.upgradeSaved(saved, emptyList()))
        assertEquals(HomeLayout.DEFAULT_ROWS.map { it.key }, upgraded.map { it.key })
        assertFalse(upgraded.first { it.key == "WATCHLIST" }.shown)
        assertFalse(upgraded.first { it.key == "RECENTLY_ADDED" }.shown)
    }

    @Test
    fun `lists that were never moved go to the list group with the new order`() {
        val saved = earlierDefault.replace("CONTINUE_WATCHING,", "CONTINUE_WATCHING,!online:b,online:a,")
        // The smart list "x" was never saved: it was showing under Continue watching.
        val upgraded = HomeLayout.decode(HomeLayout.upgradeSaved(saved, listOf("x")))
        assertEquals(listOf("RECOMMENDED", "online:b", "online:a", "list:x", "SERVER_ROWS"), upgraded.map { it.key }.dropWhile { it != "RECOMMENDED" }.take(5))
        assertFalse(upgraded.first { it.key == "online:b" }.shown)
    }

    @Test
    fun `an arranged home keeps its order`() {
        val saved = "ON_NOW,CONTINUE_WATCHING,WATCHLIST,RECOMMENDED,!LIBRARY_ADDED,FAVOURITES,FOR_YOU,SERVER_ROWS"
        assertEquals(null, HomeLayout.upgradeSaved(saved, emptyList()))
        // Moving only a list is arranging too.
        val movedList = "online:a,$earlierDefault"
        assertEquals(null, HomeLayout.upgradeSaved(movedList, emptyList()))
    }

    @Test
    fun `an arranged home keeps a smart list where it was showing`() {
        val saved = "ON_NOW,CONTINUE_WATCHING,WATCHLIST,RECOMMENDED,!LIBRARY_ADDED,FAVOURITES,FOR_YOU,SERVER_ROWS"
        val upgraded = HomeLayout.upgradeSaved(saved, listOf("x"))
        assertEquals(listOf("ON_NOW", "CONTINUE_WATCHING", "list:x", "WATCHLIST"), keys(upgraded).take(4))
    }

    @Test
    fun `a home with nothing saved needs no upgrade`() {
        assertEquals(null, HomeLayout.upgradeSaved(null, listOf("x")))
        assertEquals(null, HomeLayout.upgradeSaved("", emptyList()))
    }

    @Test
    fun `reset puts the default order back and keeps what is hidden`() {
        val arranged = HomeLayout().withLists(listOf("x"), listOf("a"))
            .moved(HomeRowType.FAVOURITES, -99).moved("online:a", -99).toggled(HomeRowType.ON_NOW).toggled("list:x")
        val reset = arranged.inDefaultOrder(smart = listOf("x"), online = listOf("a"))
        assertEquals(
            listOf("CONTINUE_WATCHING", "WATCHLIST", "ON_NOW", "COMING_SOON", "TRENDING", "RECOMMENDED", "list:x", "online:a", "SERVER_ROWS", "FAVOURITES", "RECENTLY_ADDED"),
            reset.rows.map { it.key },
        )
        assertEquals(listOf("ON_NOW", "list:x", "SERVER_ROWS", "RECENTLY_ADDED"), reset.rows.filter { !it.shown }.map { it.key })
    }

    @Test
    fun `an arranged home gets Coming soon and Trending now under the last of what you were watching`() {
        val saved = "ON_NOW,FAVOURITES,CONTINUE_WATCHING,!WATCHLIST,RECOMMENDED,!LIBRARY_ADDED,FOR_YOU,SERVER_ROWS"
        val decoded = HomeLayout.decode(saved)
        assertEquals(listOf("CONTINUE_WATCHING", "WATCHLIST", "COMING_SOON", "TRENDING", "RECOMMENDED"), decoded.map { it.key }.subList(2, 7))
        assertEquals(true, decoded.first { it.key == "TRENDING" }.shown)
        assertEquals(true, decoded.first { it.key == "COMING_SOON" }.shown)
        // Nothing else moves or changes, apart from More for you leaving for Discover and the servers' rows turning off.
        val added = setOf("TRENDING", "COMING_SOON")
        assertEquals(saved.replace(",FOR_YOU,SERVER_ROWS", ",!SERVER_HOME_ROWS"), HomeLayout.encode(decoded.filter { it.key !in added }))
    }

    @Test
    fun `Trending now stays where it was put`() {
        val moved = HomeLayout().moved(HomeRowType.TRENDING, 99).toggled(HomeRowType.TRENDING)
        assertEquals(moved.rows, HomeLayout.decode(HomeLayout.encode(moved.rows)))
    }

    @Test
    fun `an update turns the servers' own rows off and takes More for you off Home, keeping the order`() {
        val saved = "ON_NOW,CONTINUE_WATCHING,WATCHLIST,RECOMMENDED,FOR_YOU,SERVER_ROWS,FAVOURITES"
        val decoded = HomeLayout.decode(saved)
        assertFalse(decoded.any { it.key == "FOR_YOU" })
        assertFalse(decoded.first { it.key == "SERVER_ROWS" }.shown)
        assertEquals(listOf("ON_NOW", "CONTINUE_WATCHING", "WATCHLIST", "RECOMMENDED", "SERVER_ROWS", "FAVOURITES"), decoded.map { it.key }.filter { it != "TRENDING" && it != "RECENTLY_ADDED" && it != "COMING_SOON" })
        // Turned back on, it stays on.
        val on = HomeLayout(rows = decoded).toggled(HomeRowType.SERVER_ROWS)
        assertEquals(true, HomeLayout.decode(HomeLayout.encode(on.rows)).first { it.key == "SERVER_ROWS" }.shown)
    }

    @Test
    fun `a new home starts without the servers' own rows`() {
        assertFalse(HomeLayout.DEFAULT_ROWS.first { it.type == HomeRowType.SERVER_ROWS }.shown)
        assertFalse(HomeLayout().shownRows.contains(HomeRowType.SERVER_ROWS))
    }

    @Test
    fun `Coming soon stays where it was put`() {
        val moved = HomeLayout().moved(HomeRowType.COMING_SOON, 99).toggled(HomeRowType.COMING_SOON)
        assertEquals(moved.rows, HomeLayout.decode(HomeLayout.encode(moved.rows)))
    }
}
