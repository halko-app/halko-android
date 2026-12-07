// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.data.catalog.CatalogStores
import tv.halko.app.data.catalog.JdbcCatalogSql

class CalendarScopeTest {
    private fun ref(id: String) = MediaRef(SourceId("s"), id)
    private fun show(id: String, title: String) = MediaItem(ref(id), MediaType.SHOW, title)
    private fun episode(id: String, show: String?, showTitle: String) =
        CalendarEntry(MediaItem(ref(id), MediaType.EPISODE, "Ep", showTitle = showTitle, showRef = show?.let(::ref)), "2026-12-06")

    @Test
    fun `a section's calendar keeps only its own shows`() {
        val nba = show("nba", "NBA")
        val entries = listOf(
            episode("e1", "nba", "NBA"),
            episode("e2", "fallout", "Fallout"),
            // No show reference: matched by the show's name.
            episode("e3", null, "nba"),
            // TMDB airings use the show itself.
            CalendarEntry(nba.copy(seasonNumber = 2, episodeNumber = 1), "2026-12-07"),
        )
        val sql = JdbcCatalogSql()
        try {
            val store = CatalogStores.fresh(sql)
            store.read(SourceId("s"), "sport", nba)
            store.read(SourceId("s"), "drama", show("fallout", "Fallout"))
            val (refs, names) = CalendarScope.asked(entries)
            val held = store.heldIn(listOf(SourceId("s") to "sport"), refs, names)
            assertEquals(listOf("e1", "e3", "nba"), CalendarScope.within(entries, held).map { it.item.ref.itemId })
        } finally {
            sql.close()
        }
    }
}
