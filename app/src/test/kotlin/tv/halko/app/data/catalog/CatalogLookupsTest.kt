// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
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

/** Small questions answered through the indexes: which servers have a title, which titles a library holds. */
class CatalogLookupsTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)

    @After fun close() = sql.close()

    private val c = SourceId("c")

    private fun hostsOf(vararg items: MediaItem, hidden: Set<String> = emptySet()): List<List<String>> {
        val hosts = ServerHosts.of(store.hostRows(items.toList(), hidden))
        return items.map { item -> hosts.of(item).map { it.value } }
    }

    @Test
    fun `a title's servers are its own first, then every server with a shared id of the same type`() {
        store.read(A, "films", film(A, "1", "One", ExternalIds(imdb = "tt1")))
        store.read(B, "films", film(B, "2", "One", ExternalIds(imdb = "tt1", tmdb = 5)))
        store.read(c, "films", film(c, "3", "One", ExternalIds(tmdb = 5)))
        store.read(c, "shows", MediaItem(MediaRef(c, "4"), MediaType.SHOW, "Other", externalIds = ExternalIds(imdb = "tt1")))

        // Asked from a server card that isn't catalogued itself: its own server still comes first.
        val fromServer = film(SourceId("d"), "x", "One", ExternalIds(imdb = "tt1"))
        assertEquals(listOf(listOf("d", "a", "b")), hostsOf(fromServer))
        assertEquals(listOf(listOf("b", "a", "c")), hostsOf(film(B, "2", "One", ExternalIds(imdb = "tt1", tmdb = 5))))
    }

    @Test
    fun `libraries that are off and titles without ids add no servers`() {
        store.read(A, "films", film(A, "1", "One", ExternalIds(imdb = "tt1")))
        store.read(B, "hidden", film(B, "2", "One", ExternalIds(imdb = "tt1")))

        assertEquals(listOf(listOf("c", "a")), hostsOf(film(c, "9", "One", ExternalIds(imdb = "tt1")), hidden = setOf("b/hidden")))
        assertEquals(listOf(listOf("c")), hostsOf(film(c, "9", "One")))
    }

    @Test
    fun `many titles are asked in one go, past the limit on query values`() {
        val many = (1..1_200).map { film(A, "$it", "Film $it", ExternalIds(tmdb = it.toLong())) }
        store.read(A, "films", *many.toTypedArray())
        store.read(B, "films", film(B, "x", "Film 1100", ExternalIds(tmdb = 1_100)))

        val asked = many.map { it.copy(ref = MediaRef(c, it.ref.itemId)) }
        val hosts = ServerHosts.of(store.hostRows(asked))
        assertEquals(listOf("c", "a", "b"), hosts.of(asked[1_099]).map { it.value })
        assertEquals(listOf("c", "a"), hosts.of(asked[0]).map { it.value })
    }

    @Test
    fun `a library is asked which of some titles it holds, by reference and by stored name`() {
        store.read(A, "sport", MediaItem(MediaRef(A, "nba"), MediaType.SHOW, "The NBA"), film(A, "f1", "Final"))
        store.read(A, "drama", MediaItem(MediaRef(A, "fo"), MediaType.SHOW, "Fallout"))

        val held = store.heldIn(
            listOf(A to "sport"),
            refs = listOf(MediaRef(A, "nba"), MediaRef(A, "fo"), MediaRef(B, "nba")),
            names = listOf(TitleKey.of("NBA"), TitleKey.of("Fallout"), TitleKey.of("Final")),
        )

        assertEquals(setOf(MediaRef(A, "nba")), held.refs)
        assertEquals(setOf(TitleKey.of("NBA"), TitleKey.of("Final")), held.names)
        assertEquals(CatalogStore.Held(emptySet(), emptySet()), store.heldIn(emptyList(), listOf(MediaRef(A, "nba")), listOf("nba")))
    }
}
