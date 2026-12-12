// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import java.net.ServerSocket
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** What Halko does when a server answers in an unexpected way: missing counts, short pages, refusals, silence. */
class JfServerAnswersTest {
    private val den = SourceId("den")

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private val sent = ArrayList<Request>()

    /** A fake server: [answer] gives (status, body) for "METHOD path" (no leading slash) and the query. */
    private fun client(answer: (key: String, query: Map<String, String>) -> Pair<Int, String>) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request().also { synchronized(sent) { sent += it } }
        val query = request.url.queryParameterNames.associateWith { request.url.queryParameter(it).orEmpty() }
        val (code, body) = answer(request.method + " " + request.url.encodedPath.removePrefix("/"), query)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun http(client: OkHttpClient, flavour: JfFlavour = JfFlavour.JELLYFIN) =
        JellyfinHttp(client, Host, flavour, "http://192.168.1.20:8096".toHttpUrl(), "token-1", "user-1")

    private fun source(answer: (key: String, query: Map<String, String>) -> Pair<Int, String>) =
        JellyfinSource(SourceConfig(den, "jellyfin", "Den", emptyMap()), http(client(answer)), Host)

    private fun film(n: Int, playedAt: Long = 0) =
        """{"Id":"m$n","Type":"Movie","Name":"Film $n","ProviderIds":{"Imdb":"tt$n"},"UserData":{"Played":true,"LastPlayedDate":"${Instant.ofEpochMilli(playedAt)}"}}"""

    // Browsing

    @Test fun `a full page without a count is followed by the next page`() = runBlocking {
        val source = source { _, q ->
            val from = q["StartIndex"]!!.toInt()
            val page = (from until minOf(from + q["Limit"]!!.toInt(), 75)).joinToString(",") { film(it) }
            200 to """{"Items":[$page]}"""
        }
        val library = MediaRef(den, "lib-1")
        val first = source.browse(library, BrowseQuery(), null)
        assertEquals(60, first.items.size)
        assertEquals("60", first.nextCursor)
        val second = source.browse(library, BrowseQuery(), first.nextCursor)
        assertEquals(15, second.items.size)
        assertNull(second.nextCursor)
    }

    // Watch history

    @Test fun `a short history page is not the end when the server says there are more`() = runBlocking {
        val total = 250
        val source = source { _, q ->
            // A server that sends at most 50 at a time, whatever was asked.
            val from = q["StartIndex"]!!.toInt()
            val page = (from until minOf(from + 50, total)).joinToString(",") { film(it, playedAt = 1_000_000_000_000L - it) }
            200 to """{"Items":[$page],"TotalRecordCount":$total}"""
        }
        assertEquals(total, source.watchedSince(0).size)
    }

    @Test fun `a server that sends the same history page again fails the read instead of looping`() = runBlocking {
        var asked = 0
        val source = source { _, _ ->
            asked++
            val page = (0 until 100).joinToString(",") { film(it, playedAt = 1_000_000_000_000L - it) }
            200 to """{"Items":[$page]}"""
        }
        val result = withTimeoutOrNull(10_000) {
            try {
                source.watchedSince(0)
                fail("expected the read to fail")
            } catch (e: ProviderException) {
                assertFalse(e.message!!.contains("HTTP"))
            }
        }
        assertNotNull("the read never ended", result)
        assertEquals(2, asked)
    }

    @Test fun `a history page that repeats earlier plays counts each play once`() = runBlocking {
        val source = source { _, q ->
            // Plays came in between the two pages: the second starts 50 back, overlapping the first.
            val from = if (q["StartIndex"] == "0") 0 else 50
            val page = (from until minOf(from + 100, 150)).joinToString(",") { film(it, playedAt = 1_000_000_000_000L - it) }
            200 to """{"Items":[$page],"TotalRecordCount":150}"""
        }
        val plays = source.watchedSince(0).map { it.ref.itemId }
        assertEquals(150, plays.size)
        assertEquals(plays.distinct(), plays)
    }

    @Test fun `without a count, history is read until an empty page`() = runBlocking {
        val source = source { _, q ->
            // A server that sends at most 50 at a time and no count.
            val from = q["StartIndex"]!!.toInt()
            val page = (from until minOf(from + 50, 120)).joinToString(",") { film(it, playedAt = 1_000_000_000_000L - it) }
            200 to """{"Items":[$page]}"""
        }
        assertEquals(120, source.watchedSince(0).size)
    }

    // Episodes and extras

    @Test fun `an episode without a season id lists only its own season`() = runBlocking {
        val episode = """{"Id":"e5","Type":"Episode","SeriesId":"s1","SeasonId":" ","ParentIndexNumber":2,"IndexNumber":5}"""
        fun ep(season: Int, n: Int) = """{"Id":"e$season-$n","Type":"Episode","SeriesId":"s1","ParentIndexNumber":$season,"IndexNumber":$n}"""
        val source = source { key, _ ->
            when (key) {
                "GET Items/e5" -> 200 to episode
                "GET Shows/s1/Episodes" -> 200 to """{"Items":[${ep(1, 1)},${ep(2, 1)},${ep(2, 2)},${ep(3, 1)}]}"""
                else -> 404 to ""
            }
        }
        assertEquals(listOf("e2-1", "e2-2"), source.seasonEpisodes(MediaRef(den, "e5")).map { it.ref.itemId })
    }

    @Test fun `a refused list of extras keeps the trailer`() = runBlocking {
        val source = source { key, _ ->
            when (key) {
                "GET Items/m1" -> 200 to """{"Id":"m1","Type":"Movie","Name":"Film","LocalTrailerCount":1}"""
                "GET Items/m1/LocalTrailers" -> 200 to """[{"Id":"t1","Name":"Trailer"}]"""
                "GET Items/m1/SpecialFeatures" -> 500 to ""
                else -> 404 to ""
            }
        }
        val details = source.details(MediaRef(den, "m1"))
        assertEquals("t1", details.trailer?.ref?.itemId)
    }

    @Test fun `trailer links are YouTube's own addresses only`() {
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("https://www.youtube.com/watch?v=abcdefghijk"))
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("https://m.youtube.com/watch?feature=share&v=abcdefghijk"))
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("https://www.youtube.com/shorts/abcdefghijk"))
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("https://www.youtube.com/embed/abcdefghijk"))
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("http://youtu.be/abcdefghijk?t=4"))
        assertNull(JellyfinMapper.youtubeId("https://example.org/watch?v=abcdef"))
        assertNull(JellyfinMapper.youtubeId("https://example.org/youtu.be/abc123XYZ"))
        assertNull(JellyfinMapper.youtubeId("https://www.youtube.com/watch?v=abcdef!xyz"))
        assertNull(JellyfinMapper.youtubeId("https://notyoutube.com/watch?v=abcdefghijk"))
        assertEquals("abcdefghijk", JellyfinMapper.youtubeId("youtube.com/watch?v=abcdefghijk"))
        assertNull(JellyfinMapper.youtubeId("not a link"))
    }

    // Playback

    private val request = PlaybackRequest(
        videoCodecs = setOf("h264"),
        audioCodecs = setOf("aac"),
        containers = setOf("mkv"),
        supportsHdr = false,
        supportsDolbyVision = false,
    )

    @Test fun `a stream address on another host gets no token and no headers`() = runBlocking {
        val source = source { key, _ ->
            when (key) {
                "GET Items/m1" -> 200 to """{"Id":"m1","Type":"Movie","Name":"Film","MediaSources":[{"Id":"ms1"}]}"""
                "POST Items/m1/PlaybackInfo" -> 200 to
                    """{"PlaySessionId":"p1","MediaSources":[{"Id":"ms1","TranscodingUrl":"https://media.example.net/x.m3u8?VideoCodec=copy"}]}"""
                else -> 404 to ""
            }
        }
        val session = source.startPlayback(MediaRef(den, "m1"), request)
        assertFalse(session.url.contains("token-1"))
        assertTrue(session.headers.isEmpty())
    }

    @Test fun `a stream address on the server itself carries the token`() = runBlocking {
        val source = source { key, _ ->
            when (key) {
                "GET Items/m1" -> 200 to """{"Id":"m1","Type":"Movie","Name":"Film","MediaSources":[{"Id":"ms1"}]}"""
                "POST Items/m1/PlaybackInfo" -> 200 to
                    """{"PlaySessionId":"p1","MediaSources":[{"Id":"ms1","TranscodingUrl":"/videos/m1/master.m3u8?VideoCodec=copy"}]}"""
                else -> 404 to ""
            }
        }
        val session = source.startPlayback(MediaRef(den, "m1"), request)
        assertTrue(session.url.contains("ApiKey=token-1"))
        assertTrue(session.headers.containsKey("Authorization"))
    }

    private fun session(client: OkHttpClient) = JellyfinPlaybackSession(
        url = "http://192.168.1.20:8096/videos/m1/master.m3u8",
        headers = emptyMap(),
        isTranscode = true,
        subtitles = emptyList(),
        startPositionMs = 0,
        durationMs = null,
        markers = emptyList(),
        chapters = emptyList(),
        previews = null,
        itemId = "m1",
        mediaSourceId = "ms1",
        playSessionId = "p1",
        playMethod = "Transcode",
        http = http(client),
    )

    @Test fun `the conversion is ended even when the stop report fails`() = runBlocking {
        val session = session(client { key, _ -> if (key == "POST Sessions/Playing/Stopped") 500 to "" else 204 to "" })
        try {
            session.stop(1_000, 2_000)
            fail("expected the failed stop report")
        } catch (e: JfHttpException) {
            assertEquals(500, e.code)
        }
        assertTrue(sent.any { it.method == "DELETE" && it.url.encodedPath == "/Videos/ActiveEncodings" })
    }

    @Test fun `the conversion is ended even when the stop is cancelled`() = runBlocking {
        val stopping = kotlinx.coroutines.CompletableDeferred<Unit>()
        val session = session(client { key, _ ->
            if (key == "POST Sessions/Playing/Stopped") { stopping.complete(Unit); Thread.sleep(300) }
            204 to ""
        })
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { session.stop(1_000, 2_000) }
        stopping.await()
        job.cancel()
        job.join()
        assertTrue(synchronized(sent) { sent.any { it.method == "DELETE" && it.url.encodedPath == "/Videos/ActiveEncodings" } })
    }

    @Test fun `two reports sent together make one start`() = runBlocking {
        val session = session(client { _, _ -> Thread.sleep(100); 204 to "" })
        val reports = (1..2).map { n ->
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { session.reportProgress(n * 10L, 2_000, PlayerState.PLAYING) }
        }
        reports.forEach { it.join() }
        assertEquals(listOf("/Sessions/Playing", "/Sessions/Playing/Progress"), synchronized(sent) { sent.map { it.url.encodedPath } })
    }

    @Test fun `a refused start report is sent again as a start`() = runBlocking {
        var refuse = true
        val session = session(client { key, _ ->
            if (key == "POST Sessions/Playing" && refuse) { refuse = false; 503 to "" } else 204 to ""
        })
        runCatching { session.reportProgress(0, 2_000, PlayerState.PLAYING) }
        session.reportProgress(10, 2_000, PlayerState.PLAYING)
        session.reportProgress(20, 2_000, PlayerState.PLAYING)
        assertEquals(
            listOf("/Sessions/Playing", "/Sessions/Playing", "/Sessions/Playing/Progress"),
            sent.map { it.url.encodedPath },
        )
    }

    // A silent server

    @Test fun `a timeout ends a request to a server that never answers`() = runBlocking {
        ServerSocket(0).use { server ->
            // Accepts the connection and then says nothing.
            val held = ArrayList<java.net.Socket>()
            val acceptor = thread(isDaemon = true) { runCatching { while (true) held += server.accept() } }
            val slow = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
            val http = JellyfinHttp(slow, Host, JfFlavour.JELLYFIN, "http://127.0.0.1:${server.localPort}".toHttpUrl(), "token-1", "user-1")
            val started = System.nanoTime()
            val answer = withTimeoutOrNull(500) { http.get("Users/user-1") }
            val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertNull(answer)
            assertTrue("took $tookMs ms", tookMs < 5_000)
            held.forEach { it.close() }
            acceptor.interrupt()
        }
    }
}
