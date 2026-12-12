// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class IdClosureTest {
    private fun film(source: String, imdb: String? = null, tmdb: Long? = null, tvdb: Long? = null, title: String = "Film") =
        MediaItem(MediaRef(SourceId(source), "1"), MediaType.MOVIE, title, externalIds = ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb))

    /** A catalogue held in memory that answers as the id indexes do. */
    private fun lookupIn(catalogue: List<MediaItem>, asked: MutableList<Set<String>> = mutableListOf()) = IdClosure.Lookup { imdb, tmdb, tvdb ->
        asked += imdb
        catalogue.filter { it.externalIds.imdb in imdb || it.externalIds.tmdb in tmdb || it.externalIds.tvdb in tvdb }
    }

    private val sources = listOf(SourceId("a"), SourceId("b"), SourceId("c"))

    @Test
    fun `a copy linked only through another copy is found`() {
        val a = film("a", tmdb = 5)
        val b = film("b", imdb = "tt1", tmdb = 5)
        val c = film("c", imdb = "tt1")
        val other = film("a", imdb = "tt9", title = "Other")
        val catalogue = listOf(a, b, c, other)
        val found = IdClosure.widen(listOf(c), lookupIn(catalogue))
        assertEquals(setOf(a.ref.source, b.ref.source, c.ref.source), found.map { it.ref.source }.toSet())
    }

    @Test
    fun `widened copies merge as the whole catalogue does`() {
        val a = film("a", tmdb = 5)
        val b = film("b", imdb = "tt1", tmdb = 5)
        val c = film("c", imdb = "tt1")
        val catalogue = listOf(film("a", imdb = "tt9", title = "Other"), c, a, b)
        assertEquals(listOf(c, a, b), CatalogManager.merge(catalogue).last().copies)
        val whole = CatalogManager.merge(catalogue, sources).single { it.copies.size > 1 }
        val partial = CatalogManager.merge(IdClosure.widen(listOf(b), lookupIn(catalogue)), sources).single()
        assertEquals(whole.copies.map { it.ref.source }, partial.copies.map { it.ref.source })
        assertEquals(whole.primary.ref, partial.primary.ref)
    }

    @Test
    fun `an id is asked about once`() {
        val asked = mutableListOf<Set<String>>()
        val b = film("b", imdb = "tt1", tmdb = 5)
        val c = film("c", imdb = "tt1", tmdb = 5)
        IdClosure.widen(listOf(b), lookupIn(listOf(b, c), asked))
        assertEquals(1, asked.size)
    }

    @Test
    fun `titles without ids stay alone`() {
        val bare = film("a")
        assertEquals(listOf(bare), IdClosure.widen(listOf(bare), lookupIn(listOf(bare, film("b")))))
    }

    @Test
    fun `nothing found gives nothing`() {
        assertEquals(emptyList<MediaItem>(), IdClosure.widen(emptyList(), lookupIn(emptyList())))
    }
}
