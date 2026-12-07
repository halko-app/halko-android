// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.B
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.film
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read

/** Which copies the catalogue counts as one title, and that a title keeps its number. */
class CatalogGroupsTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)
    private val c = SourceId("c")

    @After fun close() = sql.close()

    /** A title's number once the round's regroup has run, as the manager runs it after each round of reads. */
    private fun gid(source: SourceId, id: String): Long {
        store.regroup()
        return sql.query("SELECT gid FROM item WHERE source = ? AND id = ?", listOf(source.value, id)) { r -> r.next(); r.long(0) }
    }

    @Test
    fun `until the round's regroup, a new copy stands alone under a number of its own`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")), film(A, "2", "Beta", ExternalIds(imdb = "tt1")))

        val provisional = sql.query("SELECT gid FROM item ORDER BY id") { r -> buildList { while (r.next()) add(r.long(0)) } }
        assertEquals(2, provisional.toSet().size)
        assertEquals(true, provisional.all { it < 0 })
    }

    @Test
    fun `grouping a page at a time gives the same titles as all at once`() {
        val films = (1..30).map { film(A, "$it", "F$it", ExternalIds(imdb = "tt${it % 7}", tmdb = (it % 5).toLong().takeIf { it > 0 })) }
        store.read(A, "films", *films.toTypedArray())
        store.read(B, "films", *(1..9).map { film(B, "$it", "G$it", ExternalIds(tvdb = (it % 3).toLong() + 1, imdb = "tt$it".takeIf { _ -> it > 6 })) }.toTypedArray())
        fun groups() = sql.query("SELECT source, id, gid FROM item") { r ->
            buildList { while (r.next()) add(Triple(r.string(0), r.string(1), r.long(2))) }
        }.groupBy({ it.third }, { "${it.first}/${it.second}" }).values.map { it.toSet() }.toSet()

        store.regroup(page = 1)
        val small = groups()
        sql.exec("UPDATE item SET gid = -rowid")
        store.regroup()

        assertEquals(groups(), small)
    }

    @Test
    fun `copies sharing an id are linked even when one of them is still waiting for the fill`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(c, "films", film(c, "1", "Alpha", ExternalIds(imdb = "tt1")))
        // The lowest row, first in the set, as a title kept from before an upgrade.
        sql.exec("UPDATE item SET gid = NULL WHERE source = 'a'")

        store.regroup()
        val numbers = sql.query("SELECT source, gid FROM item ORDER BY source") { r -> buildList { while (r.next()) add(r.stringOrNull(1)) } }

        assertEquals(null, numbers[0])
        assertEquals(numbers[1], numbers[2])
    }

    @Test
    fun `a number below 1 is not carried through a read, so it can't be shared by chance`() {
        store.read(A, "films", film(A, "1", "One"), film(A, "2", "Two"))
        // The round's regroup didn't run: both keep their own numbers below 1.
        store.read(A, "films", film(A, "9", "New"), film(A, "1", "One"), film(A, "2", "Two"))

        val numbers = sql.query("SELECT gid FROM item") { r -> buildList { while (r.next()) add(r.long(0)) } }
        assertEquals(3, numbers.toSet().size)
    }

    @Test
    fun `a title added again between reads keeps its number`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        val before = gid(A, "1")
        store.addItems(A, "films", listOf(film(A, "1", "Alpha", ExternalIds(imdb = "tt1"))))

        assertEquals(before, gid(A, "1"))
    }

    @Test
    fun `streaming a page at a time gives every title whole, even one bigger than a page`() {
        val big = (1..5).map { film(A, "big$it", "Big", ExternalIds(imdb = "tt0")) }
        val small = (1..7).map { film(A, "s$it", "Small $it", ExternalIds(imdb = "tt${it / 2 + 1}")) }
        store.read(A, "films", *(big + small).toTypedArray())
        store.regroup()

        fun titles(page: Int) = ArrayList<Set<String>>().also { seen ->
            store.forEachTitle(MediaType.MOVIE, listOf(A), page = page) { t -> seen += t.copies.map { it.ref.itemId }.toSet() }
        }
        val whole = titles(1000)
        assertEquals(5, whole.size)
        for (page in listOf(1, 2, 3, 4)) assertEquals("page $page", whole, titles(page))
    }

    @Test
    fun `copies sharing an id are one title, others are not`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")), film(A, "2", "Beta", ExternalIds(imdb = "tt2")))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1")))

        assertEquals(gid(A, "1"), gid(B, "1"))
        assertNotEquals(gid(A, "1"), gid(A, "2"))
    }

    @Test
    fun `copies linked through a third are one title, whatever the order`() {
        store.read(c, "films", film(c, "1", "Alpha", ExternalIds(tmdb = 7)))
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1", tmdb = 7)))

        assertEquals(setOf(gid(A, "1")), setOf(gid(B, "1"), gid(c, "1")))
    }

    @Test
    fun `a film and a show with the same id stay apart`() {
        val show = MediaItem(MediaRef(B, "1"), MediaType.SHOW, "Alpha", externalIds = ExternalIds(tmdb = 7))
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(tmdb = 7)))
        store.read(B, "shows", show)

        assertNotEquals(gid(A, "1"), gid(B, "1"))
    }

    @Test
    fun `titles without ids, or with empty ones, are each their own title`() {
        store.read(A, "films", film(A, "1", "Alpha"), film(A, "2", "Alpha"), film(A, "3", "Beta", ExternalIds(imdb = "")), film(A, "4", "Gamma", ExternalIds(imdb = "")))

        assertEquals(4, listOf("1", "2", "3", "4").map { gid(A, it) }.toSet().size)
    }

    @Test
    fun `a title keeps its number when its library is read again`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")), film(A, "2", "Beta", ExternalIds(imdb = "tt2")))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1")))
        val before = gid(A, "1") to gid(A, "2")

        store.read(A, "films", film(A, "2", "Beta", ExternalIds(imdb = "tt2")), film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))

        assertEquals(before, gid(A, "1") to gid(A, "2"))
        assertEquals(gid(A, "1"), gid(B, "1"))
    }

    @Test
    fun `when the copy linking two others goes, one keeps the number and the other gets a new one`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(c, "films", film(c, "1", "Alpha", ExternalIds(tmdb = 7)))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1", tmdb = 7)))
        val joined = gid(A, "1")

        store.dropLibrary(B.value, "films")

        assertNotEquals(gid(A, "1"), gid(c, "1"))
        assertEquals(1, listOf(gid(A, "1"), gid(c, "1")).count { it == joined })
    }

    @Test
    fun `new titles added between reads join their copies`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(B, "films")
        store.addItems(B, "films", listOf(film(B, "9", "Alpha", ExternalIds(imdb = "tt1"))))

        assertEquals(gid(A, "1"), gid(B, "9"))
    }

    @Test
    fun `titles stream one merged title at a time, copies in server order`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")), film(A, "2", "Beta"))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1")))

        val seen = ArrayList<MergedTitle>()
        store.regroup()
        store.forEachTitle(MediaType.MOVIE, listOf(B, A)) { seen += it }

        assertEquals(2, seen.size)
        val alpha = seen.single { it.primary.title == "Alpha" }
        assertEquals(listOf(B, A), alpha.copies.map { it.ref.source })
    }

    @Test
    fun `streamed titles leave out servers not asked for and hidden libraries`() {
        store.read(A, "films", film(A, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(B, "films", film(B, "1", "Alpha", ExternalIds(imdb = "tt1")))
        store.read(B, "kids", film(B, "2", "Beta"))

        val seen = ArrayList<MergedTitle>()
        store.regroup()
        store.forEachTitle(MediaType.MOVIE, listOf(A, B), hidden = setOf("b/films", "b/kids")) { seen += it }

        assertEquals(listOf(listOf(A)), seen.map { t -> t.copies.map { it.ref.source } })
    }
}
