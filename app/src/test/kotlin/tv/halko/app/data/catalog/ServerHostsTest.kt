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

class ServerHostsTest {
    private val plex = SourceId("plex-1")
    private val silo = SourceId("silo-1")
    private val jelly = SourceId("jf-1")

    private val hosts = ServerHosts.of(
        listOf(
            ServerHosts.Row(silo, "MOVIE", ExternalIds(imdb = "tt1")),
            ServerHosts.Row(plex, "MOVIE", ExternalIds(imdb = "tt1", tmdb = 5)),
            ServerHosts.Row(jelly, "MOVIE", ExternalIds(tmdb = 5)),
            ServerHosts.Row(jelly, "SHOW", ExternalIds(imdb = "tt2")),
        ),
    )

    private fun movie(source: SourceId, ids: ExternalIds, type: MediaType = MediaType.MOVIE) =
        MediaItem(MediaRef(source, "x"), type, "Film", externalIds = ids)

    @Test
    fun ownServerFirstThenEveryOtherCopy() {
        assertEquals(listOf(plex, silo, jelly), hosts.of(movie(plex, ExternalIds(imdb = "tt1", tmdb = 5))))
    }

    @Test
    fun otherServersFollowServerPriorityWhateverOrderTheyWereFoundIn() {
        val found = listOf(
            ServerHosts.Row(jelly, "MOVIE", ExternalIds(tmdb = 5)),
            ServerHosts.Row(silo, "MOVIE", ExternalIds(imdb = "tt1", tmdb = 5)),
        )
        val priority = listOf(silo, jelly, plex)
        val item = movie(plex, ExternalIds(imdb = "tt1", tmdb = 5))
        assertEquals(listOf(plex, silo, jelly), ServerHosts.of(found, priority).of(item))
        assertEquals(listOf(plex, silo, jelly), ServerHosts.of(found.reversed(), priority).of(item))
    }

    @Test
    fun typeMustMatch() {
        assertEquals(listOf(plex), hosts.of(movie(plex, ExternalIds(imdb = "tt2"))))
    }

    @Test
    fun titlesWithoutIdsStayOnTheirOwnServer() {
        assertEquals(listOf(silo), hosts.of(movie(silo, ExternalIds())))
        assertEquals(listOf(silo), ServerHosts.of(emptyList()).of(movie(silo, ExternalIds(imdb = "tt1"))))
    }
}
