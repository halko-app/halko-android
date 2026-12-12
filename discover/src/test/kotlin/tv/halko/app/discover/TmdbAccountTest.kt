// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SignInPoll
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.WatchlistUnsupported
import tv.halko.app.provider.awaitApproval

class TmdbAccountTest {
    private val key = "0123456789abcdef0123456789abcdef"
    private val token = "6bc047b88f669d1fb86574f06381005d93d3517a"
    private val asked = mutableListOf<Request>()

    private fun client(reply: (Request) -> Pair<Int, String>) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request().also { asked += it }
        val (code, body) = reply(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun account(reply: (Request) -> Pair<Int, String>) = TmdbAccountService(client { r ->
        if (r.url.encodedPath == "/3/account") 200 to """{"id":9,"username":"sam"}""" else reply(r)
    }, key) { "session-1" }

    private fun body(r: Request) = Buffer().also { r.body!!.writeTo(it) }.readUtf8()

    @Test
    fun `the viewer approves at an address, with no code to type`() = runTest {
        val code = TmdbSignIn(client { 200 to """{"success":true,"request_token":"$token"}""" }, key).requestCode()
        assertEquals("https://www.themoviedb.org/authenticate/$token", code.verificationUrl)
        assertEquals("", code.userCode)
    }

    @Test
    fun `a token that isn't one never becomes an address`() = runTest {
        val odd = TmdbSignIn(client { 200 to """{"success":true,"request_token":"../evil?x=1"}""" }, key)
        assertTrue(runCatching { odd.requestCode() }.exceptionOrNull() is ProviderException)
    }

    @Test
    fun `it waits until the viewer approves`() = runTest {
        var tries = 0
        val signIn = TmdbSignIn(client { r ->
            when {
                "token/new" in r.url.encodedPath -> 200 to """{"request_token":"$token"}"""
                tries++ < 2 -> 401 to """{"success":false,"status_code":17,"status_message":"Session denied."}"""
                else -> 200 to """{"success":true,"session_id":"session-1"}"""
            }
        }, key)
        assertEquals("session-1", signIn.awaitApproval(signIn.requestCode()).access)
        assertEquals("""{"request_token":"$token"}""", body(asked.last()))
    }

    @Test
    fun `a refused or expired approval ends it`() = runTest {
        val signIn = TmdbSignIn(client { r ->
            if ("token/new" in r.url.encodedPath) 200 to """{"request_token":"$token"}"""
            else 401 to """{"status_code":33,"status_message":"Invalid request token."}"""
        }, key)
        assertTrue(signIn.poll(signIn.requestCode()) is SignInPoll.Ended)
    }

    @Test
    fun `signing out ends the session`() = runTest {
        TmdbSignIn(client { 200 to """{"success":true}""" }, key).signOut(ServiceTokens("session-1", null, null))
        assertEquals("DELETE", asked.single().method)
        assertEquals("""{"session_id":"session-1"}""", body(asked.single()))
    }

    @Test
    fun `the watchlist is films and shows in turn, every page`() = runTest {
        val tmdb = account { r ->
            val page = r.url.queryParameter("page")!!.toInt()
            200 to if ("movies" in r.url.encodedPath) """{"page":$page,"total_pages":2,"results":[{"id":${page}1},{"id":${page}2}]}"""
            else """{"page":$page,"total_pages":1,"results":[{"id":5}]}"""
        }
        assertEquals(
            listOf(MediaType.MOVIE to 11L, MediaType.SHOW to 5L, MediaType.MOVIE to 12L, MediaType.MOVIE to 21L, MediaType.MOVIE to 22L),
            tmdb.pullWatchlist().map { it.type to it.ids.tmdb },
        )
        assertEquals("/3/account/9/watchlist/movies", asked[1].url.encodedPath)
        assertEquals("session-1", asked[1].url.queryParameter("session_id"))
        assertEquals("created_at.desc", asked[1].url.queryParameter("sort_by"))
    }

    @Test
    fun `the whole watchlist or none of it, since a missing title counts as removed`() = runTest {
        fun pages(total: Int, empty: Int = -1) = account { r ->
            val page = r.url.queryParameter("page")!!.toInt()
            200 to """{"page":$page,"total_pages":$total,"results":[${if (page == empty) "" else (1..20).joinToString(",") { """{"id":${page * 100 + it}}""" }}]}"""
        }
        assertEquals(2 * 60 * 20, pages(60).pullWatchlist().size)
        assertTrue(runCatching { pages(60, empty = 30).pullWatchlist() }.exceptionOrNull() is ProviderException)
        assertEquals("30", asked.last().url.queryParameter("page"))
        assertTrue(runCatching { pages(60, empty = 60).pullWatchlist() }.exceptionOrNull() is ProviderException)
        assertTrue(runCatching { pages(900).pullWatchlist() }.isFailure)
        assertTrue(runCatching { account { r -> if (r.url.queryParameter("page") == "2") 500 to "" else 200 to """{"page":1,"total_pages":2,"results":[{"id":1}]}""" }.pullWatchlist() }.isFailure)
        for (body in listOf("""{"page":1,"total_pages":1}""", """{"page":1,"results":[]}""", """{"total_pages":1,"results":[]}""")) {
            assertTrue(body, runCatching { account { 200 to body }.pullWatchlist() }.exceptionOrNull() is ProviderException)
        }
        assertTrue(account { 200 to """{"page":1,"total_pages":0,"results":[]}""" }.pullWatchlist().isEmpty())
        // A title TMDB can't be told about isn't passed over as if it had been.
        assertTrue(runCatching { pages(1).addToWatchlist(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1"))) }.exceptionOrNull() is WatchlistUnsupported)
    }

    @Test
    fun `titles are added and removed, episodes left alone`() = runTest {
        val tmdb = account { 201 to """{"success":true,"status_code":1}""" }
        tmdb.addToWatchlist(SyncIdentity(MediaType.MOVIE, ExternalIds(tmdb = 603)))
        tmdb.removeFromWatchlist(SyncIdentity(MediaType.SHOW, ExternalIds(tmdb = 1399)))
        // An episode can't go on TMDB's watchlist: said so, so it isn't counted as sent.
        assertTrue(runCatching { tmdb.addToWatchlist(SyncIdentity(MediaType.EPISODE, ExternalIds(tmdb = 1399), 1, 1)) }.exceptionOrNull() is WatchlistUnsupported)
        val sent = asked.filter { it.method == "POST" }.map(::body)
        assertEquals(listOf("""{"media_type":"movie","media_id":603,"watchlist":true}""", """{"media_type":"tv","media_id":1399,"watchlist":false}"""), sent)
        assertEquals("sam", tmdb.accountName())
        assertEquals(1, asked.count { it.url.encodedPath == "/3/account" })
    }

    @Test
    fun `a session TMDB turned down can't be refreshed, so the viewer signs in again`() = runTest {
        val signIn = TmdbSignIn(client { 200 to "{}" }, key)
        assertTrue(runCatching { signIn.refresh(ServiceTokens("session-1", null, 0)) }.exceptionOrNull() is SignInExpiredException)
    }

    @Test
    fun `a session ended on TMDB asks for a new sign-in, a refused key doesn't`() = runTest {
        val ended = account { 401 to """{"status_code":3}""" }
        assertTrue(runCatching { ended.pullWatchlist() }.exceptionOrNull() is SignInExpiredException)
        val badKey = account { 401 to """{"status_code":7}""" }
        val e = runCatching { badKey.pullWatchlist() }.exceptionOrNull()
        assertFalse(e is SignInExpiredException)
        assertEquals("TMDB didn't accept your key.", e?.message)
    }

    @Test
    fun `no error names the key or the session`() = runTest {
        for (answer in listOf(500 to "oops session-1 $key", 200 to "<html>session-1 $key", 404 to """{"status_code":34}""")) {
            val e = runCatching { account { answer }.pullWatchlist() }.exceptionOrNull()!!
            val words = generateSequence<Throwable>(e) { it.cause }.joinToString { it.message.orEmpty() }
            assertFalse(words, key in words || "session-1" in words)
        }
    }
}
