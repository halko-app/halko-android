// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.simkl

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInPoll
import tv.halko.app.provider.SyncIdentity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimklTest {

    private val app = SimklApp("id", "1.0")
    private val movie = SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1"))
    private val code = ServiceCode("dev", "ABCD-EFGH", "https://simkl.com/pin", 900, 5)

    private fun service(fake: FakeService) = SimklSyncService(fake.client, app, { "token" }, lockWaitMs = 0)

    @Test
    fun everyRequestIdentifiesTheApp() = runTest {
        var url = ""
        val fake = FakeService { url = it.url.toString(); 200 to """{"user":{"name":"Viewer"}}""" }
        assertEquals("Viewer", service(fake).accountName())
        assertTrue("client_id=id" in url && "app-name=halko" in url && "app-version=1.0" in url)
    }

    @Test
    fun pollReadsTheErrorName() = runTest {
        var reply = 400 to """{"error":"authorization_pending"}"""
        val fake = FakeService { reply }
        val signIn = SimklSignIn(fake.client, app, now = { 0L })
        assertEquals(SignInPoll.Pending, signIn.poll(code))
        reply = 400 to """{"error":"slow_down"}"""
        assertEquals(SignInPoll.SlowDown, signIn.poll(code))
        reply = 400 to """{"error":"expired_token"}"""
        assertTrue(signIn.poll(code) is SignInPoll.Ended)
        reply = 200 to """{"access_token":"a","refresh_token":"r","expires_in":10}"""
        assertEquals(SignInPoll.Approved(ServiceTokens("a", "r", 10_000L)), signIn.poll(code))
        reply = 200 to """{"access_token":"b","expires_in":10}"""
        assertEquals("r", signIn.refresh(ServiceTokens("a", "r", 0)).refresh)
    }

    @Test
    fun libraryIsReadOnlyWhenSomethingChanged() = runTest {
        val fake = FakeService { 200 to """{"all":"2026-01-01T00:00:00Z"}""" }
        assertTrue(service(fake).pullWatched(1_796_068_800_000L).isEmpty())
        assertEquals(listOf("GET /sync/activities"), fake.calls)
    }

    @Test
    fun libraryIsReadWhenTheDateOfChangeIsMissingOrUnreadable() = runTest {
        for (activities in listOf("{}", """{"all":"unknown"}""", "null")) {
            val fake = FakeService { request ->
                if (request.url.encodedPath == "/sync/activities") 200 to activities else 200 to "{}"
            }
            service(fake).pullWatched(1_796_068_800_000L)
            assertTrue(activities, fake.calls.any { it.startsWith("GET /sync/all-items") })
        }
    }

    @Test
    fun aWatchlistWithNoDateOfChangeIsReadAgainBeforeARemoval() = runTest {
        var listed: String
        for (date in listOf("{}", """{"all":"unknown"}""")) {
            listed = """{"movies":[{"movie":{"ids":{"imdb":"tt9"}}}]}"""
            val fake = FakeService { request ->
                when (request.url.encodedPath) {
                    "/sync/activities" -> 200 to date
                    "/sync/all-items/movies/plantowatch" -> 200 to listed
                    else -> 200 to "{}"
                }
            }
            val service = service(fake)
            assertEquals(1, service.pullWatchlist().size)
            listed = "{}"
            service.removeFromWatchlist(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt9")))
            assertEquals(date, 2, fake.calls.count { it == "GET /sync/all-items/movies/plantowatch" })
            assertFalse(fake.calls.any { "history/remove" in it })
        }
    }

    @Test
    fun aWatchDatedAVeryLongTimeAgoStillCounts() {
        val items = SimklJson.decodeFromString(
            SimklItems.serializer(),
            """{"movies":[{"last_watched_at":"1970-01-01T00:00:01Z","movie":{"ids":{"imdb":"tt1"}}},
                 {"last_watched_at":"2020-01-01T00:00:00Z","movie":{"ids":{"imdb":"tt2"}}}]}""",
        )
        val watched = SimklSyncService.watched(items, sinceEpochMs = 1_796_068_800_000L)
        assertEquals(listOf("tt1"), watched.map { it.identity.ids.imdb })
    }

    @Test
    fun watchedKeepsMoviesEpisodesAndAnimeFilms() {
        val items = SimklJson.decodeFromString(
            SimklItems.serializer(),
            """{"movies":[{"last_watched_at":"2026-11-30T20:00:00Z","status":"completed","movie":{"ids":{"imdb":"tt1","tmdb":"11"}}},
                 {"last_watched_at":null,"status":"plantowatch","movie":{"ids":{"imdb":"tt2"}}}],
               "shows":[{"show":{"ids":{"tvdb":77}},"seasons":[{"number":2,"episodes":[{"number":5,"watched_at":"2026-11-29T10:00:00Z"},{"number":6}]}]}],
               "anime":[{"anime_type":"movie","last_watched_at":"2026-11-28T10:00:00Z","show":{"ids":{"imdb":"tt3"}}},
                 {"anime_type":"tv","show":{"ids":{"tvdb":88}},"seasons":[{"number":1,"episodes":[{"number":1,"watched_at":"2026-11-28T10:00:00Z"}]}]}]}""",
        )
        val watched = SimklSyncService.watched(items, null)
        assertEquals(listOf("tt1", "tt3", null), watched.map { it.identity.ids.imdb })
        assertEquals(11L, watched[0].identity.ids.tmdb)
        assertEquals(5, watched[2].identity.episode)
    }

    @Test
    fun removingATitleNotOnTheListLeavesHistoryAlone() = runTest {
        val fake = FakeService { request ->
            when (request.url.encodedPath) {
                "/sync/activities" -> 200 to """{"all":"2026-01-01T00:00:00Z"}"""
                "/sync/all-items/movies/plantowatch" -> 200 to """{"movies":[{"movie":{"ids":{"imdb":"tt9"}}}]}"""
                else -> 200 to "{}"
            }
        }
        val service = service(fake)
        service.removeFromWatchlist(movie)
        assertFalse(fake.calls.any { "history/remove" in it })
        service.removeFromWatchlist(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt9")))
        assertEquals("POST /sync/history/remove", fake.calls.last())
        assertEquals("""{"movies":[{"ids":{"imdb":"tt9"}}]}""", fake.bodies.last())
    }

    @Test
    fun aLockedStopScrobbleIsTriedAgain() = runTest {
        var tries = 0
        val fake = FakeService { if (tries++ == 0) 400 to """{"error":"RATE_LIMIT"}""" else 201 to "{}" }
        service(fake).scrobble(ScrobbleEvent(ScrobbleEvent.Action.STOP, movie, 90f))
        assertEquals(2, fake.calls.size)
    }

    @Test
    fun addingNamesTheList() {
        assertEquals("""{"movies":[{"to":"plantowatch","ids":{"imdb":"tt1"}}]}""", SimklSyncService.listBody(movie, "plantowatch"))
    }
}
