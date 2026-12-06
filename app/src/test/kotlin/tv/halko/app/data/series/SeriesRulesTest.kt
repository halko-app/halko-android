// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.series

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class SeriesRulesTest {

    private fun show(source: String, id: String, tmdb: Long? = null, tvdb: Long? = null) =
        MediaItem(MediaRef(SourceId(source), id), MediaType.SHOW, "Show", externalIds = ExternalIds(tmdb = tmdb, tvdb = tvdb))

    private fun episode(source: String, id: String, resolution: String? = null) =
        MediaItem(MediaRef(SourceId(source), id), MediaType.EPISODE, "Ep", seasonNumber = 2, episodeNumber = 5, resolution = resolution)

    private fun note(source: String, show: String, keys: List<String>, resolution: String? = null, at: Long = 1) =
        SeriesNote(keys = keys, source = source, show = show, resolution = resolution, at = at)

    @Test
    fun `a show is known by its ids on any server, and by its own ref`() {
        assertEquals(listOf("tmdb:7", "tvdb:9", "ref:den/s1"), SeriesNotes.keysOf(show("den", "s1", tmdb = 7, tvdb = 9)))
        val notes = listOf(note("den", "s1", listOf("tmdb:7", "ref:den/s1")))
        // The same show on another server matches through its TMDB id.
        assertEquals("den", SeriesNotes.find(notes, SeriesNotes.keysOf(show("box", "x", tmdb = 7)))?.source)
        assertNull(SeriesNotes.find(notes, SeriesNotes.keysOf(show("box", "y", tmdb = 8))))
    }

    @Test
    fun `a new note replaces the old one for that show, newest first, and the list is capped`() {
        val old = note("den", "s1", listOf("tmdb:7", "ref:den/s1"))
        val other = note("den", "s2", listOf("tmdb:8", "ref:den/s2"))
        val moved = note("box", "x", listOf("tmdb:7", "ref:box/x"), at = 2)
        assertEquals(listOf(moved, other), SeriesNotes.put(listOf(old, other), moved))
        val many = (1..5).map { note("den", "s$it", listOf("ref:den/s$it")) }
        assertEquals(3, SeriesNotes.put(many, moved, cap = 3).size)
    }

    @Test
    fun `a server that changes its id keeps its shows`() {
        val notes = listOf(note("old", "s1", listOf("tmdb:7", "ref:old/s1")), note("den", "s2", listOf("ref:den/s2")))
        val renamed = SeriesNotes.renamed(notes, "old", "new")
        assertEquals(listOf("new", "den"), renamed.map { it.source })
        assertEquals(listOf("tmdb:7", "ref:new/s1"), renamed.first().keys)
    }

    @Test
    fun `only the show's own server, a first episode or a chosen server moves the note`() {
        val onDen = note("den", "s1", emptyList())
        assertEquals(true, SeriesNotes.moves(null, "box", chosen = false))
        assertEquals(true, SeriesNotes.moves(onDen, "den", chosen = false))
        assertEquals(true, SeriesNotes.moves(onDen, "box", chosen = true))
        // A play on another server the viewer didn't choose leaves the show where it is.
        assertEquals(false, SeriesNotes.moves(onDen, "box", chosen = false))
    }

    @Test
    fun `a server chosen at a prompt is the viewer's choice for that episode, and moves the show`() {
        val episode = MediaRef(SourceId("box"), "e-chosen")
        val show = MediaRef(SourceId("box"), "show-chosen")
        assertEquals(false, ChosenServer.isChosen(episode, show))
        ChosenServer.mark(episode)
        assertEquals(true, ChosenServer.isChosen(episode, show))
        assertEquals(true, SeriesNotes.moves(note("den", "s1", emptyList()), "box", ChosenServer.isChosen(episode, show)))
    }

    @Test
    fun `an episode on the show's own server just plays`() {
        val here = episode("den", "e1")
        assertEquals(EpisodeRoute.PlayHere, EpisodeRoute.decide(here, note("den", "s1", emptyList()), there = null, thereFound = false))
    }

    @Test
    fun `an episode started elsewhere moves to the show's server`() {
        val here = episode("box", "e1")
        val there = episode("den", "e9", resolution = "1080p")
        assertEquals(EpisodeRoute.Move(there.ref), EpisodeRoute.decide(here, note("den", "s1", emptyList(), resolution = "1080p"), there, thereFound = true))
    }

    @Test
    fun `an episode missing on the show's server is asked about`() {
        val here = episode("box", "e1")
        assertEquals(EpisodeRoute.Missing, EpisodeRoute.decide(here, note("den", "s1", emptyList()), there = null, thereFound = true))
        // The show's server didn't answer: also asked, never moved silently.
        assertEquals(EpisodeRoute.Unreachable, EpisodeRoute.decide(here, note("den", "s1", emptyList()), there = null, thereFound = false))
    }

    @Test
    fun `a lower quality on the show's server is asked about when this copy keeps the quality`() {
        val here = episode("box", "e1", resolution = "1080p")
        val there = episode("den", "e9", resolution = "720p")
        assertEquals(EpisodeRoute.Lower(there.ref), EpisodeRoute.decide(here, note("den", "s1", emptyList(), resolution = "1080p"), there, thereFound = true))
        // When this copy is no better, the show's server wins anyway.
        val worse = episode("box", "e1", resolution = "480p")
        assertEquals(EpisodeRoute.Move(there.ref), EpisodeRoute.decide(worse, note("den", "s1", emptyList(), resolution = "1080p"), there, thereFound = true))
    }
}

class EpisodeFinderTest {
    private fun item(id: String, type: MediaType, season: Int?, episode: Int? = null) =
        MediaItem(MediaRef(SourceId("den"), id), type, id, seasonNumber = season, episodeNumber = episode)

    private class Fake(private val tree: Map<String, List<MediaItem>>, private val fail: Boolean = false) : tv.halko.app.provider.MediaSource {
        override val id = SourceId("den")
        override val capabilities = emptySet<tv.halko.app.provider.MediaSource.Capability>()
        override suspend fun libraries() = emptyList<tv.halko.app.core.model.Library>()
        override suspend fun browse(library: MediaRef, query: tv.halko.app.provider.BrowseQuery, cursor: String?) =
            tv.halko.app.core.model.Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = if (fail) error("offline") else tree[ref.itemId].orEmpty()
        override suspend fun startPlayback(ref: MediaRef, request: tv.halko.app.provider.PlaybackRequest): tv.halko.app.provider.PlaybackSession = error("unused")
    }

    private val tree = mapOf(
        "show" to listOf(item("s0", MediaType.SEASON, 0), item("s2", MediaType.SEASON, 2)),
        "s2" to listOf(item("e4", MediaType.EPISODE, 2, 4), item("e5", MediaType.EPISODE, 2, 5)),
    )
    private val show = MediaRef(SourceId("den"), "show")

    @Test
    fun `finds the same season and episode`() = kotlinx.coroutines.test.runTest {
        assertEquals("e5", EpisodeFinder.find(Fake(tree), show, 2, 5)?.ref?.itemId)
    }

    @Test
    fun `a missing season or episode is null, and a server that can't be asked throws`() = kotlinx.coroutines.test.runTest {
        assertNull(EpisodeFinder.find(Fake(tree), show, 3, 1))
        assertNull(EpisodeFinder.find(Fake(tree), show, 2, 9))
        assertEquals(true, runCatching { EpisodeFinder.find(Fake(tree, fail = true), show, 2, 5) }.isFailure)
    }
}
