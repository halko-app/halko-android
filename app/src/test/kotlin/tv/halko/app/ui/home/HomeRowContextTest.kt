// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.HomeRow
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.data.settings.HomeRowType

class HomeRowContextTest {
    private fun row(kind: HomeRow.Kind, id: String = kind.name) = HomeRow(kind, items = emptyList(), id = id)

    @Test fun `every kind of row maps to a row the layout has`() {
        val layout = HomeLayout(rows = HomeLayout.DEFAULT_ROWS + listOf(HomeRowPref(HomeRowType.SMART_LIST, list = "a"), HomeRowPref(HomeRowType.ONLINE_LIST, list = "b")))
        val keys = layout.rows.map { it.key }.toSet()
        // Taste rows are on Discover now, outside Home's layout.
        for (kind in HomeRow.Kind.entries - HomeRow.Kind.FOR_YOU) {
            val id = when (kind) {
                HomeRow.Kind.SMART -> HomeRowPref.LIST_PREFIX + "a"
                HomeRow.Kind.ONLINE -> HomeRowPref.ONLINE_PREFIX + "b"
                else -> kind.name
            }
            val context = row(kind, id).rowContext()
            assertTrue("$kind -> ${context.key}", context.key in keys)
        }
        assertTrue(HomeSection.OnNow(emptyList()).rowContext().key in keys)
    }

    @Test fun `hiding a row by its context key hides that row only`() {
        val layout = HomeLayout()
        val hidden = layout.withShown(row(HomeRow.Kind.WATCHLIST).rowContext().key, false)
        assertEquals(listOf(HomeRowType.WATCHLIST), hidden.rows.filter { !it.shown && it.type != HomeRowType.RECENTLY_ADDED && it.type != HomeRowType.SERVER_ROWS }.map { it.type })
    }

    @Test fun `only the rows that share a switch say so`() {
        val shared = HomeRow.Kind.entries.filter { row(it).rowContext().shared }.toSet()
        assertEquals(setOf(HomeRow.Kind.FOR_YOU, HomeRow.Kind.SERVER, HomeRow.Kind.RECENTLY_ADDED), shared)
    }

    @Test fun `lists offer to be edited and other rows do not`() {
        assertEquals(listOf(RowAction.MOVE, RowAction.HIDE, RowAction.EDIT_LIST), row(HomeRow.Kind.SMART, "list:a").rowContext().actions)
        assertEquals(listOf(RowAction.MOVE, RowAction.HIDE, RowAction.EDIT_LIST), row(HomeRow.Kind.ONLINE, "online:b").rowContext().actions)
        assertEquals(listOf(RowAction.MOVE, RowAction.HIDE), row(HomeRow.Kind.WATCHLIST).rowContext().actions)
    }

    @Test fun `the words say when several rows go together`() {
        val plain = row(HomeRow.Kind.WATCHLIST).rowContext()
        assertEquals("Move this row", plain.label(RowAction.MOVE))
        assertEquals("Hide this row", plain.label(RowAction.HIDE))
        val server = row(HomeRow.Kind.SERVER).rowContext()
        assertEquals("Move these rows", server.label(RowAction.MOVE))
        assertEquals("Hide your servers' Home rows", server.label(RowAction.HIDE))
        assertEquals("Hide the Recently added rows", row(HomeRow.Kind.RECENTLY_ADDED).rowContext().label(RowAction.HIDE))
        assertEquals("Edit this list", row(HomeRow.Kind.SMART, "list:a").rowContext().label(RowAction.EDIT_LIST))
    }

    @Test fun `the message after hiding says where to bring it back`() {
        assertTrue(HomeRowContext.HIDDEN_MESSAGE.contains("Home screen rows"))
        assertFalse(HomeRowContext.HIDDEN_MESSAGE.isBlank())
    }

    @Test fun `a list's page is reached through the group of its kind`() {
        assertEquals(listOf("Smart lists", "list:a"), HomeRowContext.settingsPath("list:a"))
        assertEquals(listOf("Online lists", "online:b"), HomeRowContext.settingsPath("online:b"))
        assertEquals(emptyList<String>(), HomeRowContext.settingsPath("WATCHLIST"))
    }
}
