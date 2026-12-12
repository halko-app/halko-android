// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType

/** Reading a profile's own requests from Seerr, for telling it when one changes. */
class SeerrRequestsTest {
    private val movie = """
        {"id":12,"status":2,"type":"movie","is4k":false,"createdAt":"2026-12-01T10:00:00.000Z","updatedAt":"2026-12-02T10:00:00.000Z",
         "media":{"id":3,"tmdbId":603,"mediaType":"movie","status":3,"status4k":1},
         "seasons":[],"requestedBy":{"id":7,"displayName":"Sam"},"modifiedBy":{"id":1}}
    """.trimIndent()

    private val show4k = """
        {"id":13,"status":2,"type":"tv","is4k":true,
         "media":{"id":4,"tmdbId":1399,"mediaType":"tv","status":5,"status4k":3},
         "seasons":[{"id":1,"seasonNumber":1,"status":5},{"id":2,"seasonNumber":2,"status":2}],
         "requestedBy":{"id":7}}
    """.trimIndent()

    @Test
    fun `a request gives its title, its status and the status of what it asked for`() {
        assertEquals(
            SeerrRequest(id = 12, type = MediaType.MOVIE, tmdbId = 603, status = 2, mediaStatus = 3, seasons = emptyList(), requestedBy = 7),
            SeerrClient.parseRequests("""{"pageInfo":{"pages":1},"results":[$movie]}""").single(),
        )
    }

    @Test
    fun `a 4K request follows the 4K copy, and a show lists its seasons' statuses`() {
        val r = SeerrClient.parseRequests("""{"results":[$show4k]}""").single()
        assertEquals(MediaType.SHOW, r.type)
        assertEquals(3, r.mediaStatus)
        assertEquals(listOf(5, 2), r.seasons)
    }

    @Test
    fun `one that can't be read is left out, not the whole list`() {
        val broken = """{"id":14,"status":1,"type":"movie","media":null}"""
        assertEquals(listOf(12L), SeerrClient.parseRequests("""{"results":[$broken,$movie]}""").map { it.id })
        assertTrue(SeerrClient.parseRequests("<html></html>").isEmpty())
    }

    @Test
    fun `a title page gives the name and the poster`() {
        assertEquals(
            SeerrTitle("The Matrix", "https://image.tmdb.org/t/p/w342/m.jpg"),
            SeerrClient.parseTitle("""{"id":603,"title":"The Matrix","posterPath":"/m.jpg"}"""),
        )
        assertEquals(SeerrTitle("Dark", null), SeerrClient.parseTitle("""{"id":1,"name":"Dark","posterPath":null}"""))
        assertNull(SeerrClient.parseTitle("""{"id":1}"""))
    }

    private fun seerr(reply: (Request) -> Pair<Int, String>): SeerrClient {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val (code, body) = reply(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(body.toResponseBody()).build()
        }).build()
        return SeerrClient(client, "http://192.168.1.20:5055", SeerrSession("c", 7, "Sam"))
    }

    @Test
    fun `the list asks for this user's requests, newest change first, and keeps only theirs`() = runBlocking {
        var asked: Request? = null
        val other = movie.replace("\"id\":12", "\"id\":20").replace("{\"id\":7,\"displayName\":\"Sam\"}", "{\"id\":9}")
        val got = seerr { asked = it; 200 to """{"results":[$movie,$other]}""" }.myRequests(take = 20)
        val url = asked!!.url
        assertEquals("/api/v1/request", url.encodedPath)
        assertEquals("7", url.queryParameter("requestedBy"))
        assertEquals("modified", url.queryParameter("sort"))
        assertEquals("20", url.queryParameter("take"))
        assertEquals("connect.sid=c", asked!!.header("Cookie"))
        // An older Seerr ignores requestedBy and gives an admin everyone's.
        assertEquals(listOf(12L), got.map { it.id })
    }

    @Test
    fun `a show with nothing left to ask for says so rather than look requested`() = runBlocking {
        // Seerr answers 202 and makes no request when every season is already requested or on a server.
        val failure = runCatching { seerr { 202 to """{"message":"No seasons available to request"}""" }.request(MediaType.SHOW, 1399) }
            .exceptionOrNull()
        assertTrue(failure is tv.halko.app.provider.ProviderException)
        assertEquals(SeerrClient.NOTHING_LEFT, failure?.message)
        // A request made is a 201, and goes through.
        seerr { 201 to show4k }.request(MediaType.SHOW, 1399)
    }

    @Test
    fun unreadableRequestsAreNotDeletions() = runBlocking {
        for (body in listOf("not JSON", """{"id":12}""")) {
            val failure = runCatching { seerr { 200 to body }.requestById(12) }.exceptionOrNull()
            assertTrue(failure is tv.halko.app.provider.ProviderException)
        }
    }

    @Test
    fun aRequestNeedsConfirmation() = runBlocking {
        for (body in listOf("""{"message":"Full"}""", """{"id":12,"success":false,"message":"Full"}""", """{"id":0,"message":"Full"}""")) {
            val failure = runCatching { seerr { 200 to body }.request(MediaType.MOVIE, 7) }.exceptionOrNull()
            assertEquals("Full", failure?.message)
        }
    }

    @Test
    fun aFailedSettingsCheckKeepsThePermissionMessage() = runBlocking {
        for (code in listOf(403, 500)) {
            val paths = mutableListOf<String>()
            val api = seerr {
                paths += it.url.encodedPath
                when (it.url.encodedPath) {
                    "/api/v1/auth/me" -> 200 to "{}"
                    "/api/v1/settings/public" -> code to ""
                    else -> 403 to ""
                }
            }
            val failure = runCatching { api.request(MediaType.MOVIE, 7) }.exceptionOrNull()
            assertEquals("Your Seerr account isn't allowed to do that.", failure?.message)
            assertTrue(paths.toString(), "/api/v1/settings/public" in paths)
        }
    }

    @Test
    fun `a request that has gone reads as null`() = runBlocking {
        assertNull(seerr { 404 to """{"message":"Request not found."}""" }.requestById(12))
        assertEquals(12L, seerr { 200 to movie }.requestById(12)?.id)
    }
}
