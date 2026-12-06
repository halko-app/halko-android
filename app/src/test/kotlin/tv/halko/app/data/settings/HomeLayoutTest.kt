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
    fun `each smart list is its own row, new ones under continue watching`() {
        val layout = HomeLayout().withLists(listOf("x", "y"))
        assertEquals(listOf("CONTINUE_WATCHING", "list:x", "list:y", "WATCHLIST"), layout.rows.take(4).map { it.key })
        val moved = layout.moved("list:y", 99).toggled("list:x")
        val back = HomeLayout(rows = HomeLayout.decode(HomeLayout.encode(moved.rows))).withLists(listOf("x", "y"))
        assertEquals(moved.rows, back.rows)
        // A deleted list's row goes; the others stay where they were.
        assertEquals(moved.rows.filter { it.key != "list:x" }, back.withLists(listOf("y")).rows)
    }

    @Test
    fun `online lists are rows of their own after the smart lists`() {
        val layout = HomeLayout().withLists(listOf("x"), listOf("tmdb:movie/top_rated"))
        assertEquals(listOf("CONTINUE_WATCHING", "list:x", "online:tmdb:movie/top_rated", "WATCHLIST"), layout.rows.take(4).map { it.key })
        assertEquals(HomeRowType.ONLINE_LIST, layout.rows[2].type)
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
        val saved = HomeLayout().withLists(emptyList(), listOf("a")).moved("online:a", -1).rows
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
}
