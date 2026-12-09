// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext

/** Reading a Silo profile's inbox into Halko's notices, and marking them read on the server. */
class SiloNoticesTest {
    private val source = SourceId("silo-1")

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private fun one(json: String) = SiloNotices.notice(SiloJson.decodeFromString(SiloNotification.serializer(), json), source)

    @Test
    fun aFulfilledRequestOpensTheTitleOnTheServer() {
        val n = one(
            """{"id":"01J0A","type":"request.fulfilled","profile_id":"p1","series_id":"movie:heat-1995","series_title":"Heat",
            "poster_url":"https://image.tmdb.org/t/p/w500/heat.jpg","reason_flags":{"request_id":"r1","tmdb_id":949,"media_type":"movie"},
            "created_at":"2026-12-09T10:00:00.000Z","read_at":null}""",
        )!!
        assertEquals("01J0A", n.id)
        assertEquals(NoticeKind.REQUEST_READY, n.kind)
        assertEquals("Heat", n.title)
        // The series id is the catalogue's content id, which is what Halko's Silo items are addressed by.
        assertEquals(NoticeTarget.Item(MediaRef(source, "movie:heat-1995")), n.opens)
        assertEquals("https://image.tmdb.org/t/p/w500/heat.jpg", n.poster)
        assertEquals(java.time.Instant.parse("2026-12-09T10:00:00Z").toEpochMilli(), n.atEpochMs)
        assertFalse(n.read)
    }

    @Test
    fun aFollowerIsToldItIsReadyWithoutCallingItTheirRequest() {
        val n = one(
            """{"id":"a","type":"request.fulfilled","series_id":"series:x","series_title":"X",
            "reason_flags":{"tmdb_id":5,"media_type":"series","follower":true},"created_at":"2026-12-09T10:00:00Z","read_at":"2026-12-09T11:00:00Z"}""",
        )!!
        assertEquals(NoticeKind.REQUEST_READY_TOLD, n.kind)
        assertTrue(n.read)
    }

    @Test
    fun aDeclineKeepsItsReasonAndOpensDiscover() {
        val n = one(
            """{"id":"d","type":"request.declined","reason_flags":{"request_id":"r2","tmdb_id":1399,"media_type":"series",
            "title":"The Show","poster_path":"/show.jpg","reason":"Already on another server"},"created_at":"2026-12-08T09:00:00Z"}""",
        )!!
        assertEquals(NoticeKind.REQUEST_DECLINED, n.kind)
        assertEquals("The Show", n.title)
        assertEquals("Already on another server", n.detail)
        assertEquals(NoticeTarget.Title(MediaType.SHOW, 1399), n.opens)
        assertEquals("https://image.tmdb.org/t/p/w342/show.jpg", n.poster)
    }

    @Test
    fun anApprovalOpensDiscover() {
        val n = one(
            """{"id":"p","type":"request.approved","reason_flags":{"tmdb_id":949,"media_type":"movie","title":"Heat"},"created_at":"2026-12-08T09:00:00Z"}""",
        )!!
        assertEquals(NoticeKind.REQUEST_APPROVED, n.kind)
        assertEquals(NoticeTarget.Title(MediaType.MOVIE, 949), n.opens)
    }

    @Test
    fun aNewEpisodeOpensTheEpisodeAndNamesIt() {
        val n = one(
            """{"id":"e","type":"episode.available","series_id":"series:sev","episode_id":"episode:sev-s02e01","series_title":"Severance",
            "episode_title":"Hello, Ms. Cobel","season_number":2,"episode_number":1,"reason_flags":{"next_up":true},"created_at":"2026-12-07T09:00:00Z"}""",
        )!!
        assertEquals(NoticeKind.NEW_EPISODE, n.kind)
        assertEquals("Severance", n.title)
        assertEquals("S2 · E1 · Hello, Ms. Cobel", n.detail)
        assertEquals(NoticeTarget.Item(MediaRef(source, "episode:sev-s02e01")), n.opens)
    }

    @Test
    fun aWatchlistArrivalOpensTheTitle() {
        val n = one(
            """{"id":"w","type":"watchlist.available","series_id":"movie:dune","series_title":"Dune","reason_flags":{"tmdb_id":438631,"media_type":"movie"},"created_at":"2026-12-07T09:00:00Z"}""",
        )!!
        assertEquals(NoticeKind.WATCHLIST_READY, n.kind)
        assertEquals(NoticeTarget.Item(MediaRef(source, "movie:dune")), n.opens)
    }

    @Test
    fun kindsHalkoDoesNotShowAndNamelessOnesAreLeftOut() {
        assertNull(one("""{"id":"i","type":"issue.reply","reason_flags":{},"created_at":"2026-12-07T09:00:00Z"}"""))
        assertNull(one("""{"id":"h","type":"webhook.failed","reason_flags":{},"created_at":"2026-12-07T09:00:00Z"}"""))
        // A title removed from the catalogue since: no name to show.
        assertNull(one("""{"id":"g","type":"watchlist.available","series_id":"movie:gone","reason_flags":{},"created_at":"2026-12-07T09:00:00Z"}"""))
    }

    @Test
    fun aMalformedFlagIsSkipped() {
        val n = one(
            """{"id":"o","type":"request.approved","reason_flags":{"tmdb_id":{"movie":5},"title":["x"],"media_type":"movie","follower":[1]},
            "series_title":"Heat","created_at":"2026-12-08T09:00:00Z"}""",
        )!!
        assertEquals("Heat", n.title)
        assertNull(n.opens)
    }

    @Test
    fun withoutAMediaTypeThereIsNoDiscoverPage() {
        // Films and shows have separate TMDB ids: guessing could open another title.
        val n = one("""{"id":"p","type":"request.approved","reason_flags":{"tmdb_id":550,"title":"A film"},"created_at":"2026-12-08T09:00:00Z"}""")!!
        assertNull(n.opens)
    }

    @Test
    fun readsTheNewestAndMarksReadOneByOne() = runTest {
        val seen = mutableListOf<Request>()
        val body = """{"items":[
            {"id":"a","type":"request.fulfilled","series_id":"movie:a","series_title":"A","reason_flags":{},"created_at":"2026-12-09T10:00:00Z","read_at":null},
            {"id":"b","type":"issue.reply","reason_flags":{},"created_at":"2026-12-09T09:00:00Z","read_at":null}
        ],"page":{"has_more":false},"read_cutoff":"c"}"""
        val notices = SiloNotices(source, http(seen) { r -> if (r.url.encodedPath.endsWith("/missing/read")) 404 to "" else 200 to body })
        val list = notices.newest(100)!!
        assertEquals(listOf("a"), list.map { it.id })
        assertEquals("all", seen.last().url.queryParameter("status"))
        assertEquals("100", seen.last().url.queryParameter("limit"))

        notices.markRead(listOf("a", "missing", "../x"))
        val posts = seen.filter { it.method == "POST" }.map { it.url.encodedPath }
        // A gone one is skipped quietly; an id that isn't a plain id is never put in a path.
        assertEquals(listOf("/api/v2/notifications/a/read", "/api/v2/notifications/missing/read"), posts)
    }

    @Test
    fun aServerWithoutAnInboxHasNone() = runTest {
        val notices = SiloNotices(source, http(mutableListOf()) { 404 to """{"type":"about:blank","detail":"not found"}""" })
        assertNull(notices.newest(100))
    }

    private fun http(seen: MutableList<Request>, answer: (Request) -> Pair<Int, String>): SiloHttp {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seen += request
            val (code, body) = answer(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return SiloHttp(client, Host, "http://192.168.1.20:8090".toHttpUrl())
    }
}
