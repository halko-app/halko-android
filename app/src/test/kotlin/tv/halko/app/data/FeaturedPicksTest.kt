// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.catalog.MergedTitle

class FeaturedPicksTest {

    private fun item(id: String, tmdb: Long? = null, type: MediaType = MediaType.MOVIE, source: String = "s", watched: Boolean = false, backdrop: String? = "b") =
        MediaItem(
            ref = MediaRef(SourceId(source), id),
            type = type,
            title = id,
            externalIds = ExternalIds(tmdb = tmdb),
            artwork = Artwork(backdrop = backdrop),
            watchState = WatchState(watched = watched),
        )

    private fun listed(tmdb: Long, type: MediaType = MediaType.MOVIE) = ListedTitle(type, ExternalIds(tmdb = tmdb))
    private fun title(vararg copies: MediaItem) = MergedTitle(copies.first(), copies.toList())

    @Test
    fun `titles trending in more charts come first, then the higher placed`() {
        val a = item("a", 1); val b = item("b", 2); val c = item("c", 3)
        val catalogue = listOf(title(a), title(b), title(c))
        val charts = listOf(
            listOf(listed(3), listed(1), listed(99)),
            listOf(listed(2), listed(1)),
        )
        // "a" is in both charts; "c" and "b" are each first among the titles found in one chart (c's chart comes first).
        assertEquals(listOf("a", "c", "b"), FeaturedPicks.trending(charts, catalogue, emptySet()).map { it.ref.itemId })
    }

    @Test
    fun `trending skips watched titles and uses a copy outside excluded libraries`() {
        val seen = item("seen", 1, watched = true)
        val inKids = item("kids-copy", 2, source = "x")
        val inMovies = item("movies-copy", 2, source = "y")
        val onlyAdult = item("adult", 3)
        val catalogue = listOf(title(seen), title(inKids, inMovies), title(onlyAdult))
        val charts = listOf(listOf(listed(1), listed(2), listed(3)))
        val picked = FeaturedPicks.trending(charts, catalogue, excluded = setOf(inKids.ref, onlyAdult.ref))
        assertEquals(listOf("movies-copy"), picked.map { it.ref.itemId })
    }

    @Test
    fun `trending titles lead, then new and recommended take turns, up to the count`() {
        val hot = item("hot", 1)
        val new1 = item("new1", 10); val new2 = item("new2", 11)
        val rec1 = item("rec1", 20); val hotAgain = item("hot-copy", 1, source = "other")
        val picked = FeaturedPicks.pick(listOf(hot), listOf(listOf(new1, new2), listOf(hotAgain, rec1)), emptySet(), count = 3)
        assertEquals(listOf("hot", "new1", "new2"), picked.map { it.ref.itemId })
    }

    @Test
    fun `new and recommended titles from excluded libraries, episodes, watched or bare titles are never featured`() {
        val ok = item("ok", 1)
        val excluded = item("adult", 2)
        val episode = item("ep", 3, type = MediaType.EPISODE)
        val watched = item("seen", 4, watched = true)
        val bare = item("bare", 5, backdrop = null)
        val show = item("show", 6, type = MediaType.SHOW)
        val picked = FeaturedPicks.pick(emptyList(), listOf(listOf(excluded, episode, watched, bare, ok, show)), setOf(excluded.ref), count = 10)
        assertEquals(listOf("ok", "show"), picked.map { it.ref.itemId })
    }

    @Test
    fun `the count defaults to ten and offers a short list of choices`() {
        assertEquals(10, FeaturedPicks.DEFAULT_COUNT)
        assertEquals(FeaturedPicks.DEFAULT_COUNT, tv.halko.app.data.settings.HomeLayout().featuredCount)
        assertEquals(15, FeaturedPicks.nextCount(10))
        assertEquals(FeaturedPicks.COUNTS.first(), FeaturedPicks.nextCount(FeaturedPicks.COUNTS.last()))
        // A count that isn't one of the choices moves to the next choice up.
        assertEquals(10, FeaturedPicks.nextCount(7))
    }
}
