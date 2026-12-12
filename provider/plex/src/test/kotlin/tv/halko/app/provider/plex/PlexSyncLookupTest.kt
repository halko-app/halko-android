// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SyncIdentity

/** Finding a title on a Plex server uses Halko's own catalogue, never a read of the whole library. */
class PlexSyncLookupTest {
    private val den = SourceId("den")

    private class Calls {
        val fetched = mutableListOf<String>()
        val asked = mutableListOf<Pair<MediaType, ExternalIds>>()
    }

    /** [later] are episodes the server lists only from its second answer on (added after the first read). */
    private fun sync(
        calls: Calls,
        catalogued: Map<Pair<MediaType, ExternalIds>, String>,
        now: () -> Long = { 0L },
        later: List<PlexMetadata> = emptyList(),
    ) = PlexSync(
        source = den,
        fetch = { path, _ ->
            calls.fetched += path
            val episodes = listOf(
                PlexMetadata(ratingKey = "e11", type = "episode", parentIndex = 1, index = 1),
                PlexMetadata(ratingKey = "e12", type = "episode", parentIndex = 1, index = 2),
                PlexMetadata(ratingKey = "e21", type = "episode", parentIndex = 2, index = 1),
            ) + if (calls.fetched.size > 1) later else emptyList()
            PlexContainer(size = episodes.size, metadata = episodes)
        },
        sections = { error("the library must not be listed to find a title") },
        catalog = { type, ids ->
            calls.asked += type to ids
            catalogued[type to ids]?.let { MediaRef(den, it) }
        },
        now = now,
    )

    private val film = ExternalIds(tmdb = 278)
    private val show = ExternalIds(tvdb = 81189)

    @Test
    fun aMovieIsFoundInTheCatalogueWithoutAskingTheServer() = runBlocking {
        val calls = Calls()
        val found = sync(calls, mapOf((MediaType.MOVIE to film) to "m1")).findLocal(SyncIdentity(MediaType.MOVIE, film))
        assertEquals(MediaRef(den, "m1"), found)
        assertEquals(emptyList<String>(), calls.fetched)
    }

    @Test
    fun aTitleNotYetCataloguedIsNotFound() = runBlocking {
        assertNull(sync(Calls(), emptyMap()).findLocal(SyncIdentity(MediaType.SHOW, show)))
    }

    @Test
    fun anEpisodeIsFoundThroughItsShowAndThatShowsEpisodeListOnly() = runBlocking {
        val calls = Calls()
        val s = sync(calls, mapOf((MediaType.SHOW to show) to "s1"))
        assertEquals(MediaRef(den, "e12"), s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 1, episode = 2)))
        assertEquals(MediaRef(den, "e21"), s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 2, episode = 1)))
        assertEquals("the show's episodes are read once", listOf("/library/metadata/s1/allLeaves"), calls.fetched)
    }

    @Test
    fun anEpisodeOfAnUncataloguedShowOrWithoutNumbersIsNotFound() = runBlocking {
        val calls = Calls()
        val s = sync(calls, mapOf((MediaType.SHOW to show) to "s1"))
        assertNull(s.findLocal(SyncIdentity(MediaType.EPISODE, ExternalIds(tvdb = 1), season = 1, episode = 1)))
        assertNull(s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = null, episode = 1)))
        assertNull(s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 9, episode = 9)))
        assertEquals("a missing number inside ten minutes does not read the list again", listOf("/library/metadata/s1/allLeaves"), calls.fetched)
    }

    @Test
    fun anEpisodeAddedLaterIsFoundByReadingTheListAgainAfterTenMinutes() = runBlocking {
        val calls = Calls()
        var clock = 0L
        val added = PlexMetadata(ratingKey = "e99", type = "episode", parentIndex = 9, index = 9)
        val s = sync(calls, mapOf((MediaType.SHOW to show) to "s1"), now = { clock }, later = listOf(added))
        assertNull(s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 9, episode = 9)))
        clock = 11 * 60 * 1000L
        assertEquals(MediaRef(den, "e99"), s.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 9, episode = 9)))
        assertEquals(listOf("/library/metadata/s1/allLeaves", "/library/metadata/s1/allLeaves"), calls.fetched)
    }
    @Test
    fun aShowIsIdentifiedByItsOwnIds() = runBlocking {
        val s = PlexSync(
            source = den,
            fetch = { _, _ ->
                PlexContainer(
                    size = 1,
                    metadata = listOf(
                        PlexMetadata(
                            ratingKey = "s1",
                            type = "show",
                            guids = listOf(PlexGuid("imdb://tt1351440"), PlexGuid("tvdb://84071")),
                        ),
                    ),
                )
            },
            sections = { emptyList() },
            catalog = { _, _ -> null },
        )
        assertEquals(
            SyncIdentity(MediaType.SHOW, ExternalIds(imdb = "tt1351440", tvdb = 84071)),
            s.identity("s1"),
        )
    }
}
