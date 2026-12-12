// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.ScrobbleEvent
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SignInPoll
import tv.halko.app.provider.SyncEntry
import tv.halko.app.provider.SyncIdentity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktTest {

    private val movie = SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1", tmdb = 11))
    private val episode = SyncIdentity(MediaType.EPISODE, ExternalIds(tvdb = 77), 2, 5)
    private val code = ServiceCode("dev", "ABCD", "https://trakt.tv/activate", 600, 5)

    private fun service(fake: FakeService) = TraktSyncService(fake.client, "id", "Halko/test", { "token" })

    @Test
    fun signInAsksWithTheClientIdOnly() = runTest {
        val fake = FakeService { 200 to """{"device_code":"dev","user_code":"ABCD","verification_url":"https://trakt.tv/activate","expires_in":600,"interval":5}""" }
        val got = TraktSignIn(fake.client, "id", "Halko/test").requestCode()
        assertEquals(code, got)
        assertEquals("""{"client_id":"id"}""", fake.bodies.single())
    }

    @Test
    fun pollReadsTraktsStatusCodes() = runTest {
        var status = 400
        val fake = FakeService { status to """{"access_token":"a","refresh_token":"r","expires_in":100}""" }
        val signIn = TraktSignIn(fake.client, "id", "Halko/test", now = { 1_000L })
        assertEquals(SignInPoll.Pending, signIn.poll(code))
        status = 429
        assertEquals(SignInPoll.SlowDown, signIn.poll(code))
        status = 418
        assertTrue(signIn.poll(code) is SignInPoll.Ended)
        status = 200
        assertEquals(SignInPoll.Approved(ServiceTokens("a", "r", 101_000L)), signIn.poll(code))
        assertFalse(fake.bodies.any { "client_secret" in it })
    }

    @Test
    fun refusedRefreshMeansSigningInAgain() {
        val fake = FakeService { 400 to """{"error":"invalid_grant"}""" }
        val signIn = TraktSignIn(fake.client, "id", "Halko/test")
        assertThrows(SignInExpiredException::class.java) { runTest { signIn.refresh(ServiceTokens("a", "r", 0)) } }
    }

    @Test
    fun anUnexpectedRefusalEndsTheSignIn() = runTest {
        val fake = FakeService { 403 to "" }
        val signIn = TraktSignIn(fake.client, "id", "Halko/test")
        assertTrue(signIn.poll(ServiceCode("d", "u", "https://trakt.tv/activate", 600, 5)) is SignInPoll.Ended)
    }

    @Test
    fun historyReadsMoviesAndEpisodes() = runTest {
        val fake = FakeService(headers = mapOf("X-Pagination-Page-Count" to "1")) {
            200 to """[{"watched_at":"2026-11-30T20:00:00.000Z","type":"movie","movie":{"ids":{"imdb":"tt1","tmdb":11}}},
              {"watched_at":"2026-11-29T10:00:00.000Z","type":"episode","episode":{"season":2,"number":5,"ids":{"tvdb":1}},"show":{"ids":{"tvdb":77}}}]"""
        }
        val entries = service(fake).pullWatched(null)
        assertEquals(listOf(movie, episode), entries.map { it.identity })
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun playsTraktAlreadyHasAreNotPostedAgain() = runTest {
        val fake = FakeService { request ->
            when {
                request.method == "POST" -> 201 to "{}"
                request.url.queryParameter("page") == "1" ->
                    200 to """[{"watched_at":"2026-11-30T20:00:00Z","type":"movie","movie":{"ids":{"imdb":"tt1"}}}]"""
                else -> 200 to "[]"
            }
        }
        val at = 1_796_068_800_000L // 2026-11-30T20:00:00Z
        service(fake).pushWatched(listOf(SyncEntry(movie, at + 60_000), SyncEntry(episode, at)))
        val posted = fake.bodies.last()
        assertFalse("tt1" in posted)
        assertTrue("\"tvdb\":77" in posted)
        assertEquals("POST /sync/history", fake.calls.last())
    }

    @Test
    fun aRepeatedScrobbleIsNotAnError() = runTest {
        val fake = FakeService { 409 to "{}" }
        service(fake).scrobble(ScrobbleEvent(ScrobbleEvent.Action.STOP, episode, 91f))
        assertEquals("POST /scrobble/stop", fake.calls.single())
        assertEquals("""{"progress":91.0,"show":{"ids":{"tvdb":77}},"episode":{"season":2,"number":5}}""", fake.bodies.single())
    }

    @Test
    fun aRefusedTokenMeansSigningInAgain() {
        val fake = FakeService { 401 to "" }
        assertThrows(SignInExpiredException::class.java) { runTest { service(fake).accountName() } }
    }
}
