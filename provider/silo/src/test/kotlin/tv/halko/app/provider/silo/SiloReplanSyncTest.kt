// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import tv.halko.app.provider.ProviderException
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.Replan
import tv.halko.app.provider.SyncIdentity

class SiloReplanSyncTest {

    private val source = SourceId("silo-1")

    private class Host(val catalog: Map<Pair<MediaType, String>, MediaRef> = emptyMap()) : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.3.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? =
            ids.imdb?.let { catalog[type to it] }
    }

    /** A fake server: answers each request from [routes] by path, recording what was sent. */
    private class FakeServer(private val routes: (path: String, query: String?) -> String) {
        val requests = ArrayList<Triple<String, String, String?>>()
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = request.body?.let { b -> Buffer().also(b::writeTo).readUtf8() }
            requests += Triple(request.method, request.url.encodedPath, body)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(routes(request.url.encodedPath, request.url.query).toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    }

    private fun http(server: FakeServer, host: HostContext = Host()) = SiloHttp(server.client, host, "http://nas:8090".toHttpUrl())

    // --- Watch sync -------------------------------------------------------------------------------------------

    @Test
    fun historyGivesFinishedWatchesSinceTheLastSync() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/history" -> """
                    {"items":[
                      {"content_id":"m1","type":"movie","imdb_id":"tt1","watch":{"media_item_id":"m1","watched_at":"2026-12-03T10:00:00Z","completed":true}},
                      {"content_id":"m2","type":"movie","imdb_id":"tt2","watch":{"media_item_id":"m2","watched_at":"2026-12-03T09:00:00Z","completed":false}},
                      {"content_id":"s1","type":"series","tvdb_id":"81189","watch":{"media_item_id":"e5","watched_at":"2026-12-02T10:00:00Z","completed":true}},
                      {"content_id":"m3","type":"movie","imdb_id":"tt3","watch":{"media_item_id":"m3","watched_at":"2026-11-01T10:00:00Z","completed":true}}
                    ],"page":{"has_more":true,"next_cursor":"c2"}}
                """.trimIndent()
                else -> error("unexpected $path")
            }
        }
        val episode = MediaItem(MediaRef(source, "e5"), MediaType.EPISODE, "Pilot", seasonNumber = 1, episodeNumber = 5)
        val sync = SiloSync(source, http(server), Host(), { episode }, { emptyList() })

        val since = java.time.Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()
        val plays = sync.watchedSince(since)

        assertEquals(listOf("m1", "e5"), plays.map { it.ref.itemId })
        assertEquals(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1")), plays[0].identity)
        assertEquals(SyncIdentity(MediaType.EPISODE, ExternalIds(tvdb = 81189), 1, 5), plays[1].identity)
        // The older entry ended the walk: the next page was never asked for.
        assertEquals(1, server.requests.size)
    }

    @Test
    fun historyThatSaysMoreButGivesNoWayOnFailsTheRead() = runTest {
        val recent = """{"content_id":"m1","type":"movie","imdb_id":"tt1","watch":{"media_item_id":"m1","watched_at":"2026-12-03T10:00:00Z","completed":true}}"""
        // No cursor fails at once; the same cursor every time is followed once, then fails.
        for ((page, reads) in listOf("""{"has_more":true}""" to 1, """{"has_more":true,"next_cursor":"c1"}""" to 2)) {
            val server = FakeServer { _, _ -> """{"items":[$recent],"page":$page}""" }
            val sync = SiloSync(source, http(server), Host(), { error("unused") }, { emptyList() })
            val e = runCatching { sync.watchedSince(0) }.exceptionOrNull()
            assertTrue("$e", e is ProviderException)
            assertEquals(reads, server.requests.size)
        }
    }

    @Test
    fun aSeriesIsIdentifiedByItsOwnIds() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/catalog/items/series:c" -> """{"content_id":"series:c","type":"series","imdb_id":"tt9","tvdb_id":"81189"}"""
                else -> error("unexpected $path")
            }
        }
        val sync = SiloSync(source, http(server), Host(), { error("unused") }, { emptyList() })

        assertEquals(
            SyncIdentity(MediaType.SHOW, ExternalIds(imdb = "tt9", tvdb = 81189)),
            sync.identity(MediaRef(source, "series:c")),
        )
    }

    @Test
    fun findLocalWalksFromTheCatalogueShowToTheEpisode() = runTest {
        val show = MediaRef(source, "show")
        val host = Host(mapOf((MediaType.SHOW to "tt9") to show, (MediaType.MOVIE to "tt1") to MediaRef(source, "m1")))
        val seasons = listOf(
            MediaItem(MediaRef(source, "s1"), MediaType.SEASON, "Season 1", seasonNumber = 1),
            MediaItem(MediaRef(source, "s2"), MediaType.SEASON, "Season 2", seasonNumber = 2),
        )
        val episodes = listOf(
            MediaItem(MediaRef(source, "e1"), MediaType.EPISODE, "One", seasonNumber = 2, episodeNumber = 1),
            MediaItem(MediaRef(source, "e2"), MediaType.EPISODE, "Two", seasonNumber = 2, episodeNumber = 2),
        )
        val sync = SiloSync(source, http(FakeServer { p, _ -> error(p) }), host, { error("unused") }, children = { ref ->
            when (ref.itemId) {
                "show" -> seasons
                "s2" -> episodes
                else -> emptyList()
            }
        })

        assertEquals("m1", sync.findLocal(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt1")))?.itemId)
        assertEquals("e2", sync.findLocal(SyncIdentity(MediaType.EPISODE, ExternalIds(imdb = "tt9"), 2, 2))?.itemId)
        assertNull(sync.findLocal(SyncIdentity(MediaType.EPISODE, ExternalIds(imdb = "tt9"), 3, 1)))
        assertNull(sync.findLocal(SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = "tt404"))))
    }

    @Test
    fun episodesOfOneShowAreFoundWithoutReadingItsListsAgain() = runTest {
        val host = Host(mapOf((MediaType.SHOW to "tt9") to MediaRef(source, "show")))
        val read = ArrayList<String>()
        val sync = SiloSync(source, http(FakeServer { p, _ -> error(p) }), host, { error("unused") }, children = { ref ->
            read += ref.itemId
            when (ref.itemId) {
                "show" -> listOf(MediaItem(MediaRef(source, "s1"), MediaType.SEASON, "Season 1", seasonNumber = 1))
                "s1" -> (1..3).map { MediaItem(MediaRef(source, "e$it"), MediaType.EPISODE, "$it", seasonNumber = 1, episodeNumber = it) }
                else -> emptyList()
            }
        })

        for (n in 1..3) assertEquals("e$n", sync.findLocal(SyncIdentity(MediaType.EPISODE, ExternalIds(imdb = "tt9"), 1, n))?.itemId)
        assertNull(sync.findLocal(SyncIdentity(MediaType.EPISODE, ExternalIds(imdb = "tt9"), 1, 9)))
        assertEquals(listOf("show", "s1"), read)
    }

    // --- Plans, sidecars and replans ------------------------------------------------------------------------

    private val planJson = """
        {"plan_id":"plan:1","plan_attempt_key":"v3:remux","delivery":"server_remux_hls",
         "stream":{"url":"/playback/transcode/s1/master.m3u8","protocol":"hls"},
         "timeline":{"player_start_seconds":0,"timeline_offset_seconds":600,"can_seek_anywhere":false},
         "source":{"duration_seconds":5400},
         "available_qualities":[
           {"label":"original","display_name":"Original","preserves_source":true},
           {"label":"1080p_8m","display_name":"1080p 8 Mbps","height":1080,"bitrate_kbps":8000}],
         "subtitle":{"mode":"off","inventory":[
           {"track_id":"x1","source":"external","language":"eng","label":"English","delivery":"sidecar","url":"/subtitles/x1.vtt"},
           {"track_id":"x2","source":"embedded","language":"fre","forced":true,"delivery":"sidecar","url":"/subtitles/x2.srt?st=1"},
           {"track_id":"x3","source":"embedded","language":"eng","delivery":"burn_in_only"},
           {"track_id":"x4","source":"external","language":"und","hearing_impaired":true,"delivery":"sidecar","url":"/subtitles/x4.ass"},
           {"track_id":"x5","source":"external","delivery":"sidecar","unplayable":true,"url":"/subtitles/x5.vtt"},
           {"track_id":"x6","source":"external","delivery":"sidecar","url":"/subtitles/x6.sup"}]}}
    """.trimIndent()

    private val plan get() = SiloJson.decodeFromString(Plan.serializer(), planJson)

    @Test
    fun sidecarsKeepPlayableFilesOnly() {
        val tracks = SiloPlaybackRequests.sidecars(plan) { "http://nas:8090/api/v2$it" }
        assertEquals(listOf("x1", "x2", "x4"), tracks.map { it.id })
        assertEquals("text/vtt", tracks[0].mimeType)
        assertEquals("http://nas:8090/api/v2/subtitles/x1.vtt", tracks[0].url)
        assertEquals("fre · Forced", tracks[1].label)
        assertEquals("application/x-subrip", tracks[1].mimeType)
        assertNull("und isn't a language", tracks[2].language)
        assertEquals("Subtitles · SDH", tracks[2].label)

        // Played as-is, the file's own embedded tracks are used instead.
        val direct = SiloPlaybackRequests.sidecars(plan.copy(delivery = "original_http")) { it }
        assertEquals(listOf("x1", "x4"), direct.map { it.id })
    }

    @Test
    fun sidecarsCarryThePlansStreamReference() {
        // The player sends no account token with its requests; the stream's own reference authorises the subtitle files.
        val signed = plan.copy(stream = plan.stream.copy(url = "/playback/transcode/s1/master.m3u8?st=ref-1&t=2"))
        val tracks = SiloPlaybackRequests.sidecars(signed) { "http://nas:8090/api/v2$it" }
        assertEquals("http://nas:8090/api/v2/subtitles/x1.vtt?st=ref-1", tracks[0].url)
        assertEquals("one it already has is kept", "http://nas:8090/api/v2/subtitles/x2.srt?st=1", tracks[1].url)
        assertEquals("text/x-ssa", tracks[2].mimeType)
        assertEquals("http://nas:8090/api/v2/subtitles/x4.ass?st=ref-1", tracks[2].url)
        // A stream without a reference (header-authenticated) leaves the files as published.
        assertEquals("http://nas:8090/api/v2/subtitles/x1.vtt", SiloPlaybackRequests.sidecars(plan) { "http://nas:8090/api/v2$it" }[0].url)
    }

    @Test
    fun theStreamReferenceGoesOnlyToTheStreamsOwnServer() {
        val elsewhere = planJson
            .replace("\"url\":\"/subtitles/x1.vtt\"", "\"url\":\"https://subs.example.org/x1.vtt\"")
            .replace("\"url\":\"/subtitles/x4.ass\"", "\"url\":\"http://nas:8090/api/v2/subtitles/x4.ass\"")
        val signed = SiloJson.decodeFromString(Plan.serializer(), elsewhere)
            .let { it.copy(stream = it.stream.copy(url = "/playback/transcode/s1/master.m3u8?st=ref-1")) }
        val absolute = { u: String -> if (u.startsWith("http")) u else "http://nas:8090/api/v2$u" }
        val tracks = SiloPlaybackRequests.sidecars(signed, absolute)
        assertEquals("another host never sees it", "https://subs.example.org/x1.vtt", tracks[0].url)
        assertEquals("the same server, written out in full, does", "http://nas:8090/api/v2/subtitles/x4.ass?st=ref-1", tracks[2].url)
    }

    @Test
    fun sidecarMimeComesFromTheExtension() {
        assertEquals("text/vtt", sidecarMime("/a/b.VTT?st=x"))
        assertEquals("text/x-ssa", sidecarMime("x.ssa"))
        assertNull(sidecarMime("x.sup"))
        assertNull(sidecarMime("noextension"))
    }

    private fun attempt(server: FakeServer): SiloAttempt {
        val request = PlaybackRequest(videoCodecs = setOf("h264"), audioCodecs = setOf("aac"), containers = setOf("mkv"), supportsHdr = false, supportsDolbyVision = false)
        val start = SiloPlaybackRequests.startBody("inst-1", "file-1", "p1", request, 600.0, Host())
        return SiloAttempt(http(server), start, "s1", "42", emptyList())
    }

    @Test
    fun sessionPutsTheStreamOnTheTitleTimeline() {
        val session = attempt(FakeServer { p, _ -> error(p) }).session(plan)
        assertEquals(600_000L, session.timelineOffsetMs)
        assertEquals(5_400_000L, session.durationMs)
        assertFalse(session.canSeekAnywhere)
        assertEquals(listOf("original", "1080p_8m"), session.qualities.map { it.label })
        assertTrue(session.qualities[0].original)
        assertEquals("1080p 8 Mbps", session.qualities[1].name)
    }

    @Test
    fun seekReplanSendsTheV3ReplanShape() = runTest {
        val next = planJson.replace("plan:1", "plan:2").replace("v3:remux", "v3:remux2").replace("600", "1800")
        val server = FakeServer { path, _ ->
            assertEquals("/api/v2/playback/s1/replan", path)
            """{"outcome":"playable","session_id":"s1","playback_plan":$next}"""
        }
        val session = attempt(server).session(plan)

        val moved = session.replan(Replan.Seek(1_800_000))
        assertNotNull(moved)
        assertEquals(1_800_000L, moved!!.timelineOffsetMs)

        val json = Json.parseToJsonElement(server.requests.single().third!!).jsonObject
        for (key in listOf(
            "protocol_version", "operation", "installation_id", "playback_attempt_id", "replan_request_id",
            "failed_plan_id", "plan_attempt_id", "plan_attempt_key", "attempted_plan_keys", "attempt_count",
            "position_seconds", "client_capabilities", "client_playback_context",
        )) {
            assertTrue("missing $key", key in json)
        }
        assertEquals("seek_reanchor", json.getValue("operation").jsonPrimitive.content)
        assertEquals("plan:1", json.getValue("failed_plan_id").jsonPrimitive.content)
        assertEquals(1800.0, json.getValue("position_seconds").jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(1, json.getValue("attempt_count").jsonPrimitive.int)
        assertEquals(listOf("v3:remux"), json.getValue("attempted_plan_keys").jsonArray.map { it.jsonPrimitive.content })
        assertTrue(json.getValue("plan_attempt_id").jsonPrimitive.content.length >= 8)
    }

    @Test
    fun failureReplanCarriesTheClassificationAndGivesUpWhenRefused() = runTest {
        val server = FakeServer { _, _ -> """{"outcome":"terminal","terminal":{"reason":"no_plan","message":"none"}}""" }
        val session = attempt(server).session(plan)

        assertNull(session.replan(Replan.Failure(5_000, "decoder_failure", "boom")))
        val json = Json.parseToJsonElement(server.requests.single().third!!).jsonObject
        assertEquals("failure_recovery", json.getValue("operation").jsonPrimitive.content)
        assertEquals("decoder_failure", json.getValue("failure").jsonObject.getValue("classification").jsonPrimitive.content)
    }

    @Test
    fun qualityReplanNamesTheChoice() = runTest {
        val server = FakeServer { _, _ -> """{"outcome":"playable","session_id":"s1","playback_plan":$planJson}""" }
        attempt(server).session(plan).replan(Replan.Quality(0, "1080p_8m"))
        val json = Json.parseToJsonElement(server.requests.single().third!!).jsonObject
        assertEquals("quality_change", json.getValue("operation").jsonPrimitive.content)
        assertEquals("1080p_8m", json.getValue("quality_preference").jsonPrimitive.content)
        // The server requires selected_tracks on every replan; an empty one keeps the tracks playing now.
        assertEquals(0, json.getValue("selected_tracks").jsonObject.size)
    }

    @Test
    fun everyReplanSendsSelectedTracks() = runTest {
        for (change in listOf(Replan.Seek(1_000), Replan.Failure(1_000, "decoder_failure", null), Replan.Reconnect(1_000), Replan.Quality(1_000, "auto"))) {
            val server = FakeServer { _, _ -> """{"outcome":"playable","session_id":"s1","playback_plan":$planJson}""" }
            attempt(server).session(plan).replan(change)
            val json = Json.parseToJsonElement(server.requests.single().third!!).jsonObject
            assertTrue("missing selected_tracks for $change", "selected_tracks" in json)
            assertTrue("missing quality_preference for $change", "quality_preference" in json)
        }
    }

    private fun attemptFrom(server: FakeServer, startSeconds: Double): SiloAttempt {
        val request = PlaybackRequest(videoCodecs = setOf("h264"), audioCodecs = setOf("aac"), containers = setOf("mkv"), supportsHdr = false, supportsDolbyVision = false)
        val start = SiloPlaybackRequests.startBody("inst-1", "file-1", "p1", request, startSeconds, Host())
        return SiloAttempt(http(server), start, "s1", "42", emptyList())
    }

    private val okServer get() = FakeServer { _, _ -> "{}" }

    @Test
    fun leavingSoonAfterStartingOverClearsTheOldResumePoint() = runTest {
        // The server drops a stop under 5 % of the runtime, which would leave the old resume point in place.
        val server = okServer
        attemptFrom(server, 0.0).session(plan).stop(8_000, 5_400_000)
        assertEquals(listOf("DELETE" to "/api/v2/progress/42/position", "DELETE" to "/api/v2/playback/s1"), server.requests.map { it.first to it.second })
    }

    @Test
    fun aResumedPlayOrALongerWatchKeepsItsResumePoint() = runTest {
        val resumed = okServer
        attemptFrom(resumed, 590.0).session(plan).stop(8_000, 5_400_000)
        assertEquals(listOf("/api/v2/playback/s1"), resumed.requests.map { it.second })

        val watched = okServer
        attemptFrom(watched, 0.0).session(plan).stop(600_000, 5_400_000)
        assertEquals(listOf("/api/v2/playback/s1"), watched.requests.map { it.second })
    }

    @Test
    fun aFailedClearStillEndsTheSession() = runTest {
        val server = FakeServer { path, _ -> if (path.startsWith("/api/v2/progress/")) error("refused") else "{}" }
        attemptFrom(server, 0.0).session(plan).stop(8_000, 5_400_000)
        assertEquals(
            listOf("DELETE" to "/api/v2/progress/42/position", "DELETE" to "/api/v2/playback/s1"),
            server.requests.map { it.first to it.second },
        )
    }

    // --- Card actions -----------------------------------------------------------------------------------------

    private fun silo(server: FakeServer) =
        SiloSource(tv.halko.app.provider.SourceConfig(source, "silo", "Den", emptyMap()), http(server), Host())

    @Test
    fun artworkWidthsFollowTheScreenOnceTheServerListsThem() = runTest {
        val queries = HashMap<String, String?>()
        val server = FakeServer { path, query ->
            queries[path] = query
            when (path) {
                "/api/v2/images/capabilities" -> """{"slot_width_params":{"poster":"poster_width","backdrop":"backdrop_width","still":"still_width"}}"""
                "/api/v2/catalog/items/m1", "/api/v2/watchlist/m1/membership" -> "{}"
                else -> error("unexpected $path")
            }
        }
        val fourK = object : HostContext by Host() {
            override val screenWidthPx = 3840
        }
        val http = SiloHttp(server.client, fourK, "http://nas:8090".toHttpUrl(), SiloCredentials("a", "r", null, onRotate = {}))
        val json = kotlinx.serialization.json.JsonObject.serializer()
        http.get("/api/v2/catalog/items/m1", emptyMap(), json)
        http.get("/api/v2/catalog/items/m1", emptyMap(), json)
        http.get("/api/v2/watchlist/m1/membership", emptyMap(), json)
        assertEquals("poster_width=600&backdrop_width=3840&still_width=1120", queries["/api/v2/catalog/items/m1"])
        assertNull(queries["/api/v2/watchlist/m1/membership"]) // takes no artwork parameters
        assertEquals(1, server.requests.count { it.second == "/api/v2/images/capabilities" })
    }

    @Test
    fun aReplyThatCantBeReadIsNotQuoted() = runTest {
        val server = FakeServer { _, _ -> """{"refresh_token":"example-secret"}""" }
        val e = runCatching {
            http(server).get("/api/v2/collections", emptyMap(), kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.json.JsonObject.serializer()))
        }.exceptionOrNull()
        assertTrue("$e", e is java.io.IOException)
        assertFalse("example-secret" in e!!.stackTraceToString())
    }

    @Test
    fun anItemIdCantSendARequestElsewhereOnTheServer() = runTest {
        val server = FakeServer { _, _ -> "{}" }
        val e = runCatching { silo(server).item(MediaRef(source, "../../auth/sessions")) }.exceptionOrNull()
        assertTrue("$e", e is tv.halko.app.provider.ProviderException)
        assertEquals(emptyList<Triple<String, String, String?>>(), server.requests)
    }

    @Test
    fun olderServersGetNoArtworkWidths() = runTest {
        val queries = HashMap<String, String?>()
        val server = FakeServer { path, query ->
            queries[path] = query
            if (path == "/api/v2/images/capabilities") "{}" else "{}"
        }
        val http = SiloHttp(server.client, Host(), "http://nas:8090".toHttpUrl(), SiloCredentials("a", "r", null, onRotate = {}))
        http.get("/api/v2/catalog", mapOf("limit" to "5"), kotlinx.serialization.json.JsonObject.serializer())
        assertEquals("limit=5", queries["/api/v2/catalog"])
    }

    @Test
    fun watchlistMembershipAndChanges() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/watchlist/m1/membership" -> """{"is_member":true}"""
                "/api/v2/watchlist/m1" -> "{}"
                else -> error("unexpected $path")
            }
        }
        val silo = silo(server)
        assertEquals(true, silo.inWatchlist(MediaRef(source, "m1")))
        silo.setInWatchlist(MediaRef(source, "m1"), add = false)
        silo.setInWatchlist(MediaRef(source, "m1"), add = true)
        assertEquals(listOf("GET", "DELETE", "PUT"), server.requests.map { it.first })
    }

    // Item details carry no progress time; only the Home cards do.
    private val homeWithOnDeck = """{"sections":[
        {"id":"cw","section_type":"continue_watching","items":[
          {"content_id":"m1","title":"Film","type":"movie","progress_updated_at":"2026-12-03T10:00:00.123Z"}]},
        {"id":"nu","section_type":"next_up","items":[
          {"content_id":"e2","title":"Two","type":"episode","series_id":"s1","season_number":1,"episode_number":2}]}]}"""

    @Test
    fun continueWatchingDismissalCarriesTheCardsProgressTime() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/home/sections" -> homeWithOnDeck
                "/api/v2/catalog/items/m1" -> """{"content_id":"m1","title":"Film","type":"movie"}"""
                "/api/v2/home/dismissals/continue_watching/m1" -> "{}"
                else -> error("unexpected $path")
            }
        }
        silo(server).hideFromContinueWatching(MediaRef(source, "m1"))
        val (method, path, body) = server.requests.last()
        assertEquals("PUT", method)
        assertEquals("/api/v2/home/dismissals/continue_watching/m1", path)
        val json = Json.parseToJsonElement(body!!).jsonObject
        assertEquals("2026-12-03T10:00:00.123Z", json.getValue("progress_updated_at").jsonPrimitive.content)
    }

    @Test
    fun aNextUpCardIsDismissedByItsShow() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/home/sections" -> homeWithOnDeck
                "/api/v2/home/dismissals/next_up/e2" -> "{}"
                else -> error("unexpected $path")
            }
        }
        silo(server).hideFromContinueWatching(MediaRef(source, "e2"))
        val (method, path, body) = server.requests.last()
        assertEquals("PUT", method)
        assertEquals("/api/v2/home/dismissals/next_up/e2", path)
        assertEquals("s1", Json.parseToJsonElement(body!!).jsonObject.getValue("series_id").jsonPrimitive.content)
    }

    // The server's default puts next episodes inside the Continue Watching row, marked by where each card came from.
    private val combinedHome = """{"sections":[
        {"id":"cw","section_type":"continue_watching","items":[
          {"content_id":"m1","title":"Film","type":"movie","item_source":"in_progress","progress_updated_at":"2026-12-03T10:00:00.123Z"},
          {"content_id":"e1","title":"Pilot","type":"episode","item_source":"next_up","series_id":"s1","season_number":1,"episode_number":1}]}]}"""

    @Test
    fun aNextEpisodeInsideContinueWatchingIsDismissedByItsShow() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/home/sections" -> combinedHome
                "/api/v2/home/dismissals/next_up/e1" -> "{}"
                else -> error("unexpected $path")
            }
        }
        assertTrue(silo(server).hideFromContinueWatching(MediaRef(source, "e1")))
        val (method, path, body) = server.requests.last()
        assertEquals("PUT", method)
        assertEquals("/api/v2/home/dismissals/next_up/e1", path)
        assertEquals("s1", Json.parseToJsonElement(body!!).jsonObject.getValue("series_id").jsonPrimitive.content)
    }

    @Test
    fun aPartWatchedCardInTheSameRowKeepsItsProgressTime() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/home/sections" -> combinedHome
                "/api/v2/home/dismissals/continue_watching/m1" -> "{}"
                else -> error("unexpected $path")
            }
        }
        assertTrue(silo(server).hideFromContinueWatching(MediaRef(source, "m1")))
        assertEquals("/api/v2/home/dismissals/continue_watching/m1", server.requests.last().second)
    }

    @Test
    fun aTitleNoLongerOnHomeSaysNothingWasTakenOff() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/home/sections" -> homeWithOnDeck
                else -> error("unexpected $path")
            }
        }
        assertFalse(silo(server).hideFromContinueWatching(MediaRef(source, "m9")))
        assertEquals(listOf("GET"), server.requests.map { it.first })
    }

    @Test
    fun themeMusicAsksForAGrantOnTheThemeOwner() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/catalog/items/e5" -> """{"content_id":"e5","type":"episode","themes":{"owner_id":"s1","items":[{"id":"7","title":"Main","duration_seconds":30}]}}"""
                "/api/v2/catalog/items/s1/themes/7/playback" -> """{"url":"/api/v2/catalog/items/s1/themes/7/audio?token=abc","delivery":"original","content_type":"audio/mpeg"}"""
                else -> error("unexpected $path")
            }
        }
        val url = silo(server).themeMusic(MediaRef(source, "e5"))
        assertEquals("http://nas:8090/api/v2/catalog/items/s1/themes/7/audio?token=abc", url)
        val (method, _, body) = server.requests.last()
        assertEquals("POST", method)
        val formats = Json.parseToJsonElement(body!!).jsonObject.getValue("accepted_formats").jsonArray
        assertTrue(formats.any { it.jsonObject.getValue("container").jsonPrimitive.content == "mp3" })
    }

    @Test
    fun noThemeMeansNoGrantRequest() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/catalog/items/m1" -> """{"content_id":"m1","type":"movie"}"""
                else -> error("unexpected $path")
            }
        }
        assertNull(silo(server).themeMusic(MediaRef(source, "m1")))
        assertEquals(1, server.requests.size)
    }

    @Test
    fun ratingsSetAndClear() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/ratings/m1" -> """{"item_id":"m1","rating":7,"rated_at":"2026-12-04T00:00:00Z"}"""
                else -> error("unexpected $path")
            }
        }
        val silo = silo(server)
        assertEquals(7, silo.userRating(MediaRef(source, "m1")))
        silo.setUserRating(MediaRef(source, "m1"), 9)
        silo.setUserRating(MediaRef(source, "m1"), null)
        assertEquals(listOf("GET", "PUT", "DELETE"), server.requests.map { it.first })
        assertEquals(9, Json.parseToJsonElement(server.requests[1].third!!).jsonObject.getValue("rating").jsonPrimitive.int)
    }

    @Test
    fun alsoInListsServerAndPersonalCollections() = runTest {
        val server = FakeServer { path, _ ->
            when (path) {
                "/api/v2/catalog/items/m1/collections" -> """{"items":[
                    {"id":"c1","source":"library","title":"Heist films","poster_url":"","poster_is_collage":false,"item_count":12,"library_id":"3"},
                    {"id":"u9","source":"user","title":"Friday night","poster_url":"/img/u9.jpg","poster_is_collage":true,"item_count":4}
                  ],"preview_items":[]}"""
                else -> error("unexpected $path")
            }
        }
        val groups = silo(server).itemCollections(MediaRef(source, "m1"))
        assertEquals(listOf("Heist films", "Friday night"), groups.map { it.title })
        assertEquals(tv.halko.app.core.model.MediaGroup.Kind.COLLECTION, groups[0].kind)
        assertEquals("3", groups[0].library)
        assertNull(groups[0].poster)
        assertEquals(tv.halko.app.core.model.MediaGroup.Kind.PLAYLIST, groups[1].kind)
    }
}
