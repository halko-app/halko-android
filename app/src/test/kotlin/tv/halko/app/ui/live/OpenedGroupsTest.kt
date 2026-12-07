// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenedGroupsTest {
    private val inner = settingsGroup("Genres", listOf(SettingRow("Drama", "")))
    private val list = SettingRow("My list", "", children = listOf(inner), key = "list:a")
    private val rows = listOf(settingsGroup("Smart lists", listOf(list)))

    @Test
    fun `follows the path by key, so a renamed group stays open`() {
        val path = listOf("Smart lists", "list:a", "Genres")
        assertEquals(listOf("Smart lists", "My list", "Genres"), openedGroups(rows, path).map { it.title })
    }

    @Test
    fun `stops at the last group that still exists`() {
        assertEquals(listOf("Smart lists"), openedGroups(rows, listOf("Smart lists", "list:gone", "Genres")).map { it.title })
        assertEquals(emptyList<String>(), openedGroups(rows, listOf("Nothing")).map { it.title })
    }

    @Test
    fun `of two groups with one title, the second one's key opens the second`() {
        // Two playlists left unnamed share the kind's name.
        val first = settingsGroup("Xtream Codes", listOf(SettingRow("Remove this playlist", "first")), key = "playlist-1")
        val second = settingsGroup("Xtream Codes", listOf(SettingRow("Remove this playlist", "second")), key = "playlist-2")

        val opened = openedGroups(listOf(first, second), listOf(second.key))

        assertEquals("second", opened.single().children!!.single().value)
    }
}
