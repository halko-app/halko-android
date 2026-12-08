// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

/** The catalogue's reads and writes, on a real SQLite database. */
class CatalogStoreTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)

    @After fun close() = sql.close()

    @Test
    fun `a library read replaces only that library`() {
        store.read(A, "films", film(A, "1", "Alpha"), film(A, "2", "Beta"))
        store.read(A, "more", film(A, "9", "Other"))
        store.read(A, "films", film(A, "3", "Gamma"))

        assertEquals(listOf("3"), store.libraryRefs(A, "films").map { it.itemId })
        assertEquals(listOf("9"), store.libraryRefs(A, "more").map { it.itemId })
        assertEquals(1000L, store.lastSync(A))
    }

    @Test
    fun `whole reads come in sort-title order and leave out hidden libraries`() {
        store.read(A, "films", film(A, "1", "The Zebra"), film(A, "2", "Apple"))
        store.read(B, "films", film(B, "3", "Mango"))

        assertEquals(listOf("Apple", "Mango", "The Zebra"), store.items(MediaType.MOVIE, listOf(A, B)).map { it.title })
        assertEquals(listOf("Apple", "The Zebra"), store.items(MediaType.MOVIE, listOf(A, B), setOf("b/films")).map { it.title })
    }

    @Test
    fun `slim reads leave out overviews and backdrops, which details fills`() {
        store.read(A, "films", film(A, "1", "Alpha").copy(overview = "About", artwork = Artwork("p", "b")))

        val slim = store.items(MediaType.MOVIE, listOf(A)).single()
        assertNull(slim.overview)
        assertEquals("p", slim.artwork.poster)
        assertEquals(Hydration.Details("About", "b"), store.details(listOf(slim.ref))[slim.ref])
    }

    @Test
    fun `external ids are read for the titles asked, leaving out those without any`() {
        store.read(A, "films", film(A, "1", "Alpha").copy(externalIds = ExternalIds(imdb = "tt1", tvdb = 7)), film(A, "2", "Beta"))

        val ids = store.externalIds(listOf(MediaRef(A, "1"), MediaRef(A, "2"), MediaRef(B, "1")))
        assertEquals(mapOf(MediaRef(A, "1") to ExternalIds(imdb = "tt1", tvdb = 7)), ids)
    }

    @Test
    fun `id lookups leave out libraries the profile can't see`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(tmdb = 11)))
        store.read(A, "kids", film(A, "2", "Beta", ExternalIds(tmdb = 22)))

        val seen = store.byExternalIds(MediaType.MOVIE, emptyList(), listOf(11L, 22L), emptyList(), listOf(A), setOf("a/films"))
        assertEquals(listOf("2"), seen.map { it.ref.itemId })
    }

    @Test
    fun `titles are found by any external id and by name`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")), film(A, "2", "Beta", ExternalIds(tmdb = 22)))
        store.read(B, "films", film(B, "3", "Gamma", ExternalIds(tvdb = 33)))

        val found = store.byExternalIds(MediaType.MOVIE, listOf("tt1"), listOf(22L), listOf(33L), listOf(A, B))
        assertEquals(setOf("1", "2", "3"), found.map { it.ref.itemId }.toSet())
        assertEquals(listOf("2"), store.byNames(MediaType.MOVIE, setOf("beta"), listOf(A, B)).map { it.ref.itemId })
        assertEquals(listOf("1"), store.copies(MediaType.MOVIE, ExternalIds(imdb = "tt1", tmdb = 999), listOf(A, B)).map { it.ref.itemId })
    }

    @Test
    fun `watched and progress marks are kept`() {
        store.read(A, "films", film(A, "1", "Alpha"))
        val ref = MediaRef(A, "1")
        store.setProgress(ref, 5_000)
        assertEquals(5_000L, store.items(MediaType.MOVIE, listOf(A)).single().watchState.positionMs)
        store.setWatched(ref, true)
        val after = store.items(MediaType.MOVIE, listOf(A)).single().watchState
        assertTrue(after.watched)
        assertEquals(0L, after.positionMs)
    }

    @Test
    fun `libraries a server no longer has are dropped`() {
        store.read(A, "films", film(A, "1", "Alpha"))
        store.read(A, "gone", film(A, "2", "Beta"))

        assertTrue(store.keepLibraries(A, setOf("films")))
        assertEquals(0, store.count(A, "gone"))
        assertEquals(1, store.count())
    }

    @Test
    fun `new titles between reads are added beside the rest`() {
        store.read(A, "films", film(A, "1", "Alpha"))
        store.addItems(A, "films", listOf(film(A, "2", "Beta")))

        assertEquals(setOf("1", "2"), store.knownIds(A, "films", listOf("1", "2", "3")))
    }

    @Test
    fun `stored genres follow each read and go with their library`() {
        fun genres() = sql.query("SELECT source || '/' || id || ':' || key FROM item_genre ORDER BY 1") { r ->
            buildList { while (r.next()) add(r.string(0)) }
        }
        store.read(A, "films", film(A, "1", "Alpha").copy(genres = listOf("Drama", "Comedy")))
        store.read(A, "films", film(A, "1", "Alpha").copy(genres = listOf("Drama")))
        store.addItems(A, "films", listOf(film(A, "2", "Beta").copy(genres = listOf("Horror"))))
        assertEquals(listOf("a/1:drama", "a/2:horror"), genres())

        store.dropLibrary(A.value, "films")
        assertEquals(emptyList<String>(), genres())
    }

    @Test
    fun `a library read by another user of the server is not served as this user's`() {
        store.read(A, "films", film(A, "1", "Alpha"), reader = "Alex")
        store.read(A, "kids", film(A, "2", "Beta"), reader = "Kids")
        store.read(B, "films", film(B, "3", "Gamma"))

        assertEquals(setOf("a/films"), store.readByOthers(mapOf(A to "Kids")))
        assertEquals(setOf("a/kids"), store.readByOthers(mapOf(A to "Alex")))
        // Servers whose user can't change aren't asked about.
        assertEquals(emptySet<String>(), store.readByOthers(emptyMap()))
    }

    @Test
    fun `a library read before the user was recorded waits for a read that records it`() {
        store.read(A, "films", film(A, "1", "Alpha"))
        assertEquals(setOf("a/films"), store.readByOthers(mapOf(A to "Kids")))

        store.read(A, "films", film(A, "1", "Alpha"), reader = "Kids")
        assertEquals(emptySet<String>(), store.readByOthers(mapOf(A to "Kids")))
    }

    @Test
    fun `when it was last watched is kept`() {
        store.read(A, "films", film(A, "1", "Alpha").copy(watchState = tv.halko.app.core.model.WatchState(lastWatchedAtEpochMs = 77)))

        assertEquals(77L, sql.query("SELECT last_watched FROM item") { r -> r.next(); r.long(0) })
    }

    @Test
    fun `passes over the catalogue share values within a page, not over the whole pass`() {
        store.read(A, "films", *(1..4).map { film(A, "$it", "Film $it").copy(genres = listOf("Drama")) }.toTypedArray())
        store.regroup()
        val scope = TitleScope(listOf(A to "films"), setOf(MediaType.MOVIE), listOf(A), merged = false)
        val merged = ArrayList<List<String>>()
        val one = ArrayList<List<String>>()

        // Two titles a page each way: a full merged page holds its last title back for the next.
        store.forEachTitle(MediaType.MOVIE, listOf(A), page = 3) { merged += it.primary.genres }
        store.forEachTitle(scope, page = 2) { one += it.primary.genres }

        for (titles in listOf(merged, one)) {
            assertEquals(4, titles.size)
            assertSame(titles[0], titles[1])
            assertNotSame(titles[1], titles[2])
            assertSame(titles[2], titles[3])
        }
    }

    @Test
    fun `a row missing its title is skipped and the rest of the read stands`() {
        store.read(A, "films", film(A, "1", "Alpha"), film(A, "2", "Beta"))
        // The schema won't store a title-less row, so the reader is shown one: id 1's title reads as absent.
        val real: CatalogSql = sql
        val faulty = object : CatalogSql by real {
            override fun <T> query(sql: String, args: List<String>, read: (CatalogSql.Rows) -> T): T =
                real.query(sql, args) { rows ->
                    read(object : CatalogSql.Rows by rows {
                        override fun isNull(i: Int): Boolean {
                            val id = rows.columns.indexOf("id")
                            return rows.isNull(i) || (rows.columns[i] == "title" && id >= 0 && rows.string(id) == "1")
                        }
                    })
                }
        }

        assertEquals(listOf("Beta"), CatalogStore { faulty }.items(MediaType.MOVIE, listOf(A)).map { it.title })
    }

    companion object {
        val A = SourceId("a")
        val B = SourceId("b")

        fun film(source: SourceId, id: String, title: String, ids: ExternalIds = ExternalIds()) =
            MediaItem(MediaRef(source, id), MediaType.MOVIE, title, externalIds = ids)

        /** One whole library read: staged, then swapped in. */
        fun CatalogStore.read(source: SourceId, library: String, vararg items: MediaItem, at: Long = 1000L, reader: String? = null) {
            clearStage()
            stage(source, library, items.toList())
            replaceFromStage(source, library, at, reader)
        }
    }
}
