// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.B
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.film
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.SortChoice

/**
 * How SQLite runs the library screens' reads by key. A read that misses its index still gives the right titles, only
 * slowly on a large library, so only its plan shows the slip.
 */
class CatalogPlansTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)

    @After fun close() = sql.close()

    private val merged = TitleScope(listOf(A to "films", B to "films"), setOf(MediaType.MOVIE), listOf(A, B), merged = true)
    private val one = TitleScope(listOf(A to "films"), setOf(MediaType.MOVIE), listOf(A, B), merged = false)

    /** Two servers' films, one title on both; then one more not yet numbered. */
    private fun catalogue() {
        store.read(A, "films", film(A, "1", "Shared", ExternalIds(tmdb = 1)), film(A, "2", "Two"), film(A, "3", "Three"))
        store.read(B, "films", film(B, "4", "Shared", ExternalIds(tmdb = 1)), film(B, "5", "Five"))
        store.regroup()
        store.addItems(A, "films", listOf(film(A, "6", "Six")))
    }

    /** SQLite's plan, one step a line, for the last query [read] sent that starts with [start]. */
    private fun planOf(start: String, read: () -> Unit): String {
        sql.sent.clear()
        read()
        val query = sql.sent.last { it.startsWith(start) }
        // The plan doesn't depend on the values: without gathered statistics SQLite plans by the indexes alone.
        val args = List(query.count { it == '?' }) { "x" }
        return sql.query("EXPLAIN QUERY PLAN $query", args) { r -> buildList { while (r.next()) add(r.string(3)) } }.joinToString("\n")
    }

    private fun assertNoScan(plan: String) {
        assertFalse(plan, Regex("""\bSCAN (TABLE )?item\b""").containsMatchIn(plan))
        assertFalse(plan, "item_library" in plan)
        assertFalse(plan, "TEMP B-TREE" in plan)
    }

    @Test
    fun `a merged screen's window looks its titles up by number`() {
        catalogue()
        val keys = store.spine(merged, LibraryFilters(), SortChoice(LibrarySort.TITLE), 0L).keys.asList()
        assertTrue(keys.any { it > 0 } && keys.any { it < 0 })

        val plan = planOf("SELECT source") { assertEquals(keys.toSet(), store.window(merged, keys).keys) }

        assertTrue(plan, "item_type_gid" in plan)
        assertNoScan(plan)
    }

    @Test
    fun `one library's window looks its copies up by row`() {
        catalogue()
        val keys = store.spine(one, LibraryFilters(), SortChoice(LibrarySort.TITLE), 0L).keys.asList()

        val plan = planOf("SELECT source") { assertEquals(keys.toSet(), store.window(one, keys).keys) }

        assertTrue(plan, "INTEGER PRIMARY KEY" in plan)
        assertNoScan(plan)
    }

    @Test
    fun `a pass over one library walks it in row order without sorting it`() {
        catalogue()
        val seen = ArrayList<String>()

        val plan = planOf("SELECT source") { store.forEachTitle(one, page = 2) { seen += it.primary.ref.itemId } }

        assertEquals(listOf("1", "2", "3", "6"), seen)
        assertTrue(plan, "INTEGER PRIMARY KEY" in plan)
        assertNoScan(plan)
        // Where to start and stop comes from the library index alone.
        val bounds = planOf("SELECT MIN(rowid)") { store.forEachTitle(one) {} }
        assertTrue(bounds, "COVERING INDEX item_library" in bounds)
    }

    @Test
    fun `a pass over one library spread thinly through the table goes through the library index`() {
        // A small library, a larger one read after it, then a new title for the small one: it lands at the top.
        store.read(A, "small", film(A, "s1", "One"), film(A, "s2", "Two"), film(A, "s3", "Three"))
        store.read(B, "big", *(1..40).map { film(B, "b$it", "Big $it") }.toTypedArray())
        store.addItems(A, "small", listOf(film(A, "s4", "Four")))
        val small = TitleScope(listOf(A to "small"), setOf(MediaType.MOVIE), listOf(A, B), merged = false)
        val seen = ArrayList<String>()

        val plan = planOf("SELECT source") { store.forEachTitle(small, page = 2) { seen += it.primary.ref.itemId } }

        // The same titles in the same order as a walk would give, without reading the other library's rows.
        assertEquals(listOf("s1", "s2", "s3", "s4"), seen)
        assertTrue(plan, "item_library" in plan)
    }

    @Test
    fun `a pass over merged titles pages through their numbers`() {
        catalogue()
        var titles = 0

        val plan = planOf("SELECT source") { store.forEachTitle(merged, page = 2) { titles++ } }

        assertEquals(5, titles)
        assertTrue(plan, "item_type_gid" in plan)
        assertFalse(plan, "TEMP B-TREE" in plan)
    }
}
