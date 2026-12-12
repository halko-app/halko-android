// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.B
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.film
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.data.sections.LibraryPlacer

/** Questions answered in SQL instead of by reading the whole catalogue. */
class CatalogQueriesTest {
    private val sql = JdbcCatalogSql()
    private val store = CatalogStores.fresh(sql)

    @After fun close() = sql.close()

    private fun show(source: SourceId, id: String, title: String, tmdb: Long? = null, watchedAt: Long? = null) =
        MediaItem(MediaRef(source, id), MediaType.SHOW, title, externalIds = ExternalIds(tmdb = tmdb), watchState = WatchState(lastWatchedAtEpochMs = watchedAt))

    @Test
    fun `smart list choices give each genre in its most common spelling, most common first, and the age ratings`() {
        store.read(A, "films", film(A, "1", "One").copy(genres = listOf("Sci-Fi", "Drama"), contentRating = "PG"), film(A, "2", "Two").copy(genres = listOf("sci-fi")))
        store.read(B, "films", film(B, "3", "Three").copy(genres = listOf("Sci-Fi", "Horror"), contentRating = "R"))
        store.read(B, "hidden", film(B, "4", "Four").copy(genres = listOf("Western"), contentRating = "NC-17"))

        val (genres, ratings) = store.choices(listOf(A, B), setOf("b/hidden"))

        assertEquals(listOf("Sci-Fi", "Drama", "Horror"), genres)
        assertEquals(setOf("PG", "R"), ratings.toSet())
    }

    @Test
    fun `a library's contents are counted as the side menu placer counts them`() {
        val titles = listOf(
            film(A, "1", "One").copy(contentRating = "G", genres = listOf("Anime")),
            film(A, "2", "Two").copy(contentRating = "R", genres = listOf("Sport")),
            film(A, "3", "Three").copy(contentRating = "PG", genres = listOf("adult", " ANIME ")),
            film(A, "4", "Four").copy(contentRating = "NC-17"),
            film(A, "5", "Five").copy(genres = listOf("Sports", "Drama")),
            film(A, "6", "Six"),
        )
        store.read(A, "films", *titles.toTypedArray())
        store.read(A, "other", film(A, "9", "Nine").copy(genres = listOf("Anime")))

        assertEquals(LibraryPlacer.contentsOf(titles.map { it.contentRating to it.genres }), store.libraryContents(A, "films"))
        assertEquals(null, store.libraryContents(A, "empty"))
    }

    @Test
    fun `trailer candidates are unwatched films, ones sharing a genre first`() {
        store.read(
            A, "films",
            film(A, "1", "Related").copy(genres = listOf("Horror")),
            film(A, "2", "Other").copy(genres = listOf("Comedy")),
            film(A, "3", "Seen").copy(genres = listOf("Horror"), watchState = WatchState(watched = true)),
        )
        store.read(A, "shows", show(A, "4", "A show"))

        val found = store.unwatchedFilms(listOf(A), emptySet(), genres = setOf("horror"), limit = 10)

        assertEquals(listOf("1", "2"), found.map { it.ref.itemId })
    }

    @Test
    fun `trailer candidates are a limited sample`() {
        store.read(A, "films", *(1..50).map { film(A, "$it", "Film $it") }.toTypedArray())

        assertEquals(10, store.unwatchedFilms(listOf(A), emptySet(), genres = emptySet(), limit = 10).size)
    }

    @Test
    fun `a show watched here comes first among recent shows at once`() {
        store.read(A, "shows", show(A, "1", "Old", tmdb = 1, watchedAt = 100), show(A, "2", "Here", tmdb = 2))
        store.regroup()

        store.setProgress(MediaRef(A, "2"), 60_000, at = 500)
        assertEquals(listOf("Here", "Old"), store.recentShows(listOf(A), emptySet(), since = 50, limit = 10).map { it.title })

        store.setWatched(MediaRef(A, "1"), true, at = 900)
        assertEquals(listOf("Old", "Here"), store.recentShows(listOf(A), emptySet(), since = 50, limit = 10).map { it.title })
    }

    @Test
    fun `recently watched shows come newest first, one copy each, only with a TMDB id`() {
        store.read(A, "shows", show(A, "1", "Old", tmdb = 1, watchedAt = 100), show(A, "2", "New", tmdb = 2, watchedAt = 300), show(A, "3", "No id", watchedAt = 400))
        store.read(B, "shows", show(B, "2", "New", tmdb = 2, watchedAt = 200), show(B, "5", "Too old", tmdb = 5, watchedAt = 10))
        store.regroup()

        val found = store.recentShows(listOf(B, A), emptySet(), since = 50, limit = 10)

        assertEquals(listOf("New", "Old"), found.map { it.title })
        assertEquals(B, found.first().ref.source)
        assertTrue(found.all { it.externalIds.tmdb != null })
    }

    @Test
    fun `different spellings on copies count once per merged title`() {
        val ids = ExternalIds(imdb = "tt1")
        store.read(A, "films", film(A, "1", "One", ids).copy(genres = listOf("Drama")))
        store.read(B, "films", film(B, "2", "One", ids).copy(genres = listOf("DRAMA")))
        store.regroup()
        val scope = TitleScope(listOf(A to "films", B to "films"), setOf(MediaType.MOVIE), listOf(A, B), merged = true)
        assertEquals(1, store.facets(scope).second.single().count)
    }
}
