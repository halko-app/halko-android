// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.mdblist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity

class MdbListTest {

    @Test
    fun watchedPageParsesBothEpisodeShapes() {
        val json = """
            {"movies":[{"last_watched_at":"2026-11-30T20:00:00Z","movie":{"title":"X","year":2020,"ids":{"imdb":"tt1","tmdb":11}}}],
             "episodes":[
               {"watched_at":"2026-11-29T10:00:00Z","season":1,"number":2,"show":{"ids":{"tvdb":77}}},
               {"last_watched_at":"2026-11-28T10:00:00Z","episode":{"season":3,"number":4},"show":{"ids":{"tmdb":88}}}
             ],
             "pagination":{"has_more":false}}
        """.trimIndent()
        val page = MdbJson.decodeFromString(MdbWatchedPage.serializer(), json)
        assertEquals(1, page.movies.size)
        assertEquals("tt1", page.movies[0].movie.ids.imdb)
        assertEquals(2, page.episodes.size)
        assertEquals(3, page.episodes[1].episode?.season)
        assertEquals(1_796_068_800_000L, MdbListSyncService.timestamp(page.movies[0].lastWatchedAt))
    }

    @Test
    fun watchedBodyGroupsEpisodesBySeason() {
        val show = ExternalIds(tvdb = 77)
        val eps = listOf(
            SyncEntry(SyncIdentity(MediaType.EPISODE, show, 2, 1), 0),
            SyncEntry(SyncIdentity(MediaType.EPISODE, show, 1, 3), 0),
            SyncEntry(SyncIdentity(MediaType.EPISODE, show, 1, 4), 0),
        )
        val body = Json.parseToJsonElement(MdbListSyncService.watchedBody(emptyList(), mapOf(show to eps))).jsonObject
        val seasons = body.getValue("shows").jsonArray.single().jsonObject.getValue("seasons").jsonArray
        assertEquals(listOf(1, 2), seasons.map { it.jsonObject.getValue("number").jsonPrimitive.int })
        assertEquals(2, seasons[0].jsonObject.getValue("episodes").jsonArray.size)
        assertEquals("1970-01-01T00:00:00Z", seasons[0].jsonObject.getValue("episodes").jsonArray[0].jsonObject.getValue("watched_at").jsonPrimitive.content)
    }

    @Test
    fun scrobbleBodiesForMoviesAndEpisodes() {
        val movie = MdbListSyncService.scrobbleBody(
            ScrobbleEvent(ScrobbleEvent.Action.START, SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1")), 12.3456f),
        )!!
        val m = Json.parseToJsonElement(movie).jsonObject
        assertEquals(12.35, m.getValue("progress").jsonPrimitive.double, 0.0001)
        assertEquals("tt1", m.getValue("movie").jsonObject.getValue("ids").jsonObject.getValue("imdb").jsonPrimitive.content)

        val episode = Json.parseToJsonElement(
            MdbListSyncService.scrobbleBody(
                ScrobbleEvent(ScrobbleEvent.Action.PAUSE, SyncIdentity(MediaType.EPISODE, ExternalIds(tvdb = 77), 2, 5), 150f),
            )!!,
        ).jsonObject
        assertEquals(100.0, episode.getValue("progress").jsonPrimitive.double, 0.0)
        val season = episode.getValue("show").jsonObject.getValue("season").jsonObject
        assertEquals(2, season.getValue("number").jsonPrimitive.int)
        assertEquals(5, season.getValue("episode").jsonObject.getValue("number").jsonPrimitive.int)

        // No ids: nothing to send.
        assertNull(MdbListSyncService.scrobbleBody(ScrobbleEvent(ScrobbleEvent.Action.STOP, SyncIdentity(MediaType.MOVIE, ExternalIds()), 50f)))
    }

    @Test
    fun scoresMapToHalkoSources() {
        val json = """{"title":"Film","ratings":[
            {"source":"imdb","value":7.8},{"source":"metacritic","value":76},{"source":"letterboxd","value":3.9},
            {"source":"trakt","value":82},{"source":"tmdb","value":77},{"source":"rogerebert","value":3.5},{"source":"tomatoes","value":null}]}"""
        val ratings = mdbRatings(MdbJson.decodeFromString(MdbMedia.serializer(), json).ratings).associate { it.source to it.value }
        org.junit.Assert.assertEquals(76f, ratings[tv.halko.app.core.model.Rating.Source.METACRITIC])
        org.junit.Assert.assertEquals(3.9f, ratings[tv.halko.app.core.model.Rating.Source.LETTERBOXD])
        org.junit.Assert.assertEquals(82f, ratings[tv.halko.app.core.model.Rating.Source.TRAKT])
        org.junit.Assert.assertEquals(7.7f, ratings.getValue(tv.halko.app.core.model.Rating.Source.TMDB), 0.001f)
        org.junit.Assert.assertFalse(tv.halko.app.core.model.Rating.Source.RT_CRITIC in ratings)
        org.junit.Assert.assertEquals(5, ratings.size)
    }
}
