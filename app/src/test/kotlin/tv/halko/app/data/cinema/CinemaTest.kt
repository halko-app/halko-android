// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.cinema

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.player.CinemaQueue

class CinemaTest {
    private fun ref(id: String) = MediaRef(SourceId("s"), id)

    private fun film(id: String, rating: String?, vararg genres: String, watched: Boolean = false) = MediaItem(
        ref = ref(id), type = MediaType.MOVIE, title = id, contentRating = rating, genres = genres.toList(),
        watchState = WatchState(watched = watched),
    )

    @Test
    fun `nothing for an older audience, nothing watched, same genre first`() {
        val feature = film("feature", "PG", "Family")
        val all = listOf(
            feature, film("other", "G", "Drama"), film("related", "PG", "Family"), film("adult", "MA 15+", "Family"),
            film("unrated", null, "Family"), film("seen", "G", "Family", watched = true),
        )
        assertEquals(listOf("related", "other"), CinemaPicks.candidates(feature, all, Random(1)).map { it.title })
    }

    @Test
    fun `reads ratings from several countries`() {
        assertEquals(0, CinemaPicks.maturity("G"))
        assertEquals(2, CinemaPicks.maturity("PG-13"))
        assertEquals(3, CinemaPicks.maturity("R 18+"))
        assertEquals(3, CinemaPicks.maturity("de/18"))
        assertNull(CinemaPicks.maturity("NR"))
    }

    @Test
    fun `trailers run in order and end at the film, once`() {
        CinemaQueue.start(ref("film"), listOf(ref("a"), ref("b")))
        assertTrue(CinemaQueue.isTrailer(ref("a")))
        assertEquals(ref("b"), CinemaQueue.after(ref("a")))
        assertEquals(ref("film"), CinemaQueue.after(ref("b")))
        assertFalse(CinemaQueue.arrive(ref("b")))
        assertTrue(CinemaQueue.arrive(ref("film")))
        assertFalse(CinemaQueue.isTrailer(ref("a")))
        assertFalse(CinemaQueue.arrive(ref("film")))
    }
}
