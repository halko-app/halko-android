// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.LibraryChange

class CatalogFreshnessTest {
    private fun film(id: String) = MediaItem(MediaRef(SourceId("den"), id), MediaType.MOVIE, id)

    @Test
    fun `the newest titles the catalogue hasn't got are added`() {
        val newest = listOf(film("n1"), film("n2"), film("old1"), film("old2"))
        assertEquals(CatalogFreshness.NewTitles.Add(listOf(film("n1"), film("n2"))), CatalogFreshness.newTitles(newest, setOf("old1", "old2"), pageFull = true))
        assertEquals(CatalogFreshness.NewTitles.None, CatalogFreshness.newTitles(newest.drop(2), setOf("old1", "old2"), pageFull = true))
    }

    @Test
    fun `a full page of new titles may hide more, so the library is read again`() {
        val newest = listOf(film("n1"), film("n2"))
        assertEquals(CatalogFreshness.NewTitles.Reread, CatalogFreshness.newTitles(newest, setOf("old1"), pageFull = true))
        // A short page is the whole library: just add them.
        assertEquals(CatalogFreshness.NewTitles.Add(newest), CatalogFreshness.newTitles(newest, emptySet(), pageFull = false))
    }

    @Test
    fun `a server's removals mean a reread, its additions a check for new titles`() {
        assertEquals(CatalogFreshness.Action.REREAD, CatalogFreshness.action(LibraryChange.REMOVED))
        assertEquals(CatalogFreshness.Action.CHECK, CatalogFreshness.action(LibraryChange.ADDED))
    }

    @Test
    fun `a dropped live connection is tried again, waiting longer each time up to ten minutes`() {
        assertEquals(30_000L, CatalogFreshness.reconnectDelay(0))
        assertEquals(60_000L, CatalogFreshness.reconnectDelay(1))
        assertEquals(600_000L, CatalogFreshness.reconnectDelay(10))
    }

    @Test
    fun `new titles are looked for every 15 minutes while Halko is on screen`() {
        assertEquals(false, CatalogFreshness.checkDue(lastCheck = 0L, now = 10 * 60_000L))
        assertEquals(true, CatalogFreshness.checkDue(lastCheck = 0L, now = 15 * 60_000L))
        assertEquals(true, CatalogFreshness.checkDue(lastCheck = null, now = 1L))
    }
}
