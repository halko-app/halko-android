// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.B

/** Bringing an older catalogue up to date, in place, without reading the servers again. */
class CatalogSchemaTest {
    private val old = JdbcCatalogSql()
    private val fresh = JdbcCatalogSql()

    @After fun close() {
        old.close()
        fresh.close()
    }

    @Test
    fun `an upgraded catalogue has the same tables, columns and indexes as a new one`() {
        version7(old)
        CatalogSchema.upgrade(old, 7)
        CatalogSchema.opened(old)
        CatalogStore { old }.fill()
        CatalogStores.fresh(fresh)

        assertEquals(shape(fresh), shape(old))
    }

    @Test
    fun `upgrading keeps every title and sync time, then fills the new values in`() {
        version7(old)
        old.exec(V7_ROW, listOf("a", "1", "tt1", null, "Drama|Comedy", "2160p", "IMDB=7.0|RT_CRITIC=91.0", null))
        old.exec(V7_ROW, listOf("b", "1", "tt1", 5, "drama", "1080p", null, null))
        old.exec(V7_ROW, listOf("b", "2", null, null, null, null, null, "Returning Series"))
        old.exec("INSERT INTO library_sync (source, library, synced_at) VALUES ('a', 'films', 1000), ('b', 'films', 1000)")

        CatalogSchema.upgrade(old, 7)
        CatalogSchema.opened(old)
        val store = CatalogStore { old }
        assertTrue(store.needsFill())
        store.fill()

        assertFalse(store.needsFill())
        assertEquals(1000L, store.lastSync(A))
        assertEquals(1000L, store.lastSync(B))
        assertEquals(3, store.count())
        val seen = ArrayList<MergedTitle>()
        store.forEachTitle(MediaType.MOVIE, listOf(A, B)) { seen += it }
        assertEquals(listOf(2, 1), seen.map { it.copies.size }.sortedDescending())
        assertEquals(
            listOf("a|1|comedy", "a|1|drama", "b|1|drama"),
            old.query("SELECT source, id, key FROM item_genre ORDER BY source, id, key") { r ->
                buildList { while (r.next()) add("${r.string(0)}|${r.string(1)}|${r.string(2)}") }
            },
        )
        assertEquals(
            listOf("a|1|5|91.0|null", "b|1|3|null|null", "b|2|null|null|1"),
            old.query("SELECT source, id, res_rank, critic, status_kind FROM item ORDER BY source, id") { r ->
                buildList { while (r.next()) add((0..4).joinToString("|") { r.stringOrNull(it) ?: "null" }) }
            },
        )
    }

    @Test
    fun `libraries read before the reading user was recorded keep their sync time but count as another user's`() {
        version7(old)
        old.exec("INSERT INTO library_sync (source, library, synced_at) VALUES ('a', 'films', 1000)")

        CatalogSchema.upgrade(old, 7)
        val store = CatalogStore { old }

        assertEquals(1000L, store.lastSync(A))
        assertEquals(setOf("a/films"), store.readByOthers(mapOf(A to "Kids")))
        assertEquals(emptySet<String>(), store.readByOthers(mapOf(B to "Kids")))
    }

    @Test
    fun `a genre table left behind by going back a version doesn't stop the next upgrade`() {
        version7(old)
        old.exec(V7_ROW, listOf("a", "1", "tt1", null, "Drama", null, null, null))
        old.exec("CREATE TABLE item_genre (source TEXT, id TEXT, key TEXT, name TEXT)")
        old.exec("INSERT INTO item_genre VALUES ('a', 'gone', 'stale', 'Stale')")
        var failure: RuntimeException? = null

        CatalogSchema.upgradeOrRebuild(old, 7) { failure = it }
        CatalogSchema.opened(old)
        CatalogStore { old }.fill()

        assertEquals(null, failure)
        assertEquals(1, CatalogStore { old }.count())
        assertEquals(listOf("drama"), old.query("SELECT key FROM item_genre") { r -> buildList { while (r.next()) add(r.string(0)) } })
    }

    @Test
    fun `a fill stopped part-way carries on from where it was`() {
        version7(old)
        for (i in 1..5) old.exec(V7_ROW, listOf("a", "$i", "tt${i % 2}", null, "Drama", null, null, null))
        CatalogSchema.upgrade(old, 7)
        CatalogSchema.opened(old)
        val store = CatalogStore { old }

        store.fill(batch = 2, batches = 1)
        assertTrue(store.needsFill())
        assertEquals(2, old.query("SELECT COUNT(*) FROM item WHERE gid IS NOT NULL") { r -> r.next(); r.long(0) }.toInt())
        old.sent.clear()
        store.fill(batch = 2)

        assertFalse(store.needsFill())
        assertEquals(3, old.sent.count { it.startsWith("UPDATE item SET res_rank") })
        assertEquals(5, old.query("SELECT COUNT(*) FROM item_genre") { r -> r.next(); r.long(0) }.toInt())
        assertEquals(2, old.query("SELECT COUNT(DISTINCT gid) FROM item") { r -> r.next(); r.long(0) }.toInt())
    }

    @Test
    fun `a regroup before the fill leaves the titles the fill hasn't reached for it`() {
        version7(old)
        old.exec(V7_ROW, listOf("a", "1", "tt1", null, "Drama", null, null, null))
        CatalogSchema.upgrade(old, 7)
        CatalogSchema.opened(old)
        val store = CatalogStore { old }
        with(CatalogStoreTest) { store.read(B, "films", CatalogStoreTest.film(B, "1", "Alpha", tv.halko.app.core.model.ExternalIds(imdb = "tt1"))) }

        store.regroup()
        assertTrue(store.needsFill())
        store.fill()

        assertEquals(listOf("drama"), old.query("SELECT key FROM item_genre WHERE source = 'a'") { r -> buildList { while (r.next()) add(r.string(0)) } })
        assertEquals(1, old.query("SELECT COUNT(DISTINCT gid) FROM item") { r -> r.next(); r.long(0) }.toInt())
    }

    @Test
    fun `copies a stopped round left standing alone wait for a regroup, not the fill`() {
        val store = CatalogStores.fresh(fresh)
        // Two reads that share a title, and no regroup after them: the round was stopped.
        with(CatalogStoreTest) {
            store.read(A, "films", CatalogStoreTest.film(A, "1", "Alpha", tv.halko.app.core.model.ExternalIds(imdb = "tt1")))
            store.read(B, "films", CatalogStoreTest.film(B, "1", "Alpha", tv.halko.app.core.model.ExternalIds(imdb = "tt1")))
        }

        assertFalse(store.needsFill())
        assertTrue(store.waitingForRegroup())
        store.regroup()

        assertFalse(store.waitingForRegroup())
        assertEquals(1, fresh.query("SELECT COUNT(DISTINCT gid) FROM item") { r -> r.next(); r.long(0) }.toInt())
    }

    @Test
    fun `a fill stopped after its last title but before its indexes is still due`() {
        version7(old)
        old.exec(V7_ROW, listOf("a", "1", "tt1", null, "Drama", null, null, null))
        CatalogSchema.upgrade(old, 7)
        CatalogSchema.opened(old)
        val store = CatalogStore { old }

        // Every title filled in one batch; the next batch, which finds none left and finishes, never ran.
        store.fill(batch = 1, batches = 1)
        assertEquals(0, old.query("SELECT COUNT(*) FROM item WHERE gid IS NULL") { r -> r.next(); r.long(0) }.toInt())
        assertTrue(store.needsFill())
        store.fill()

        assertFalse(store.needsFill())
        assertFalse(store.waitingForRegroup())
    }

    @Test
    fun `an upgrade that fails starts the catalogue again, empty`() {
        version7(old)
        old.exec(V7_ROW, listOf("a", "1", "tt1", null, null, null, null, null))
        // Something left behind that the upgrade can't add over.
        old.exec("ALTER TABLE item ADD COLUMN gid INTEGER")
        var failure: RuntimeException? = null

        CatalogSchema.upgradeOrRebuild(old, 7) { failure = it }
        CatalogSchema.opened(old)

        assertNotNull(failure)
        assertEquals(shape(freshShape()), shape(old))
        assertEquals(0, CatalogStore { old }.count())
    }

    private fun freshShape(): JdbcCatalogSql = fresh.also { CatalogStores.fresh(it) }

    /** Every table's columns and every index's columns, by name. */
    private fun shape(sql: JdbcCatalogSql): Map<String, List<String>> {
        val tables = sql.query("SELECT type, name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY name") { r ->
            buildList { while (r.next()) add(r.string(0) to r.string(1)) }
        }
        return tables.associate { (type, name) ->
            val pragma = if (type == "index") "index_info" else "table_info"
            "$type $name" to sql.query("PRAGMA $pragma($name)") { r ->
                buildList { while (r.next()) add(r.string(if (type == "index") 2 else 1)) }
            }.sorted()
        }
    }

    companion object {
        private const val V7_ROW = "INSERT INTO item (source, id, library, type, title, sort_title, imdb, tmdb, genres, resolution, ratings, show_status) " +
            "VALUES (?, ?, 'films', 'MOVIE', 'Alpha', 'alpha', ?, ?, ?, ?, ?, ?)"

        /** The catalogue as version 7 left it. */
        fun version7(sql: CatalogSql) {
            sql.exec(
                """CREATE TABLE item (source TEXT NOT NULL, id TEXT NOT NULL, library TEXT NOT NULL, type TEXT NOT NULL,
                   title TEXT NOT NULL, sort_title TEXT NOT NULL, year INTEGER, added_at INTEGER, poster TEXT, backdrop TEXT,
                   overview TEXT, imdb TEXT, tmdb INTEGER, tvdb INTEGER, watched INTEGER NOT NULL DEFAULT 0,
                   position INTEGER NOT NULL DEFAULT 0, duration INTEGER, genres TEXT, rating REAL, content_rating TEXT,
                   ratings TEXT, resolution TEXT, edition TEXT, hdr TEXT, audio TEXT, subtitles INTEGER NOT NULL DEFAULT 0,
                   version_count INTEGER, show_status TEXT, unwatched INTEGER, bitrate INTEGER, name_key TEXT, PRIMARY KEY (source, id))""",
            )
            sql.exec("CREATE INDEX item_type ON item (type, sort_title)")
            sql.exec("CREATE INDEX item_imdb ON item (type, imdb)")
            sql.exec("CREATE INDEX item_tmdb ON item (type, tmdb)")
            sql.exec("CREATE INDEX item_tvdb ON item (type, tvdb)")
            sql.exec("CREATE INDEX item_name ON item (type, name_key)")
            sql.exec("CREATE TABLE library_sync (source TEXT NOT NULL, library TEXT NOT NULL, synced_at INTEGER NOT NULL, PRIMARY KEY (source, library))")
        }
    }
}
