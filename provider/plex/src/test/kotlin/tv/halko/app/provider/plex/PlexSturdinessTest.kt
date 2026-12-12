// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SourceConfig

/** Plex against odd answers, other devices and other people's servers. */
class PlexSturdinessTest {
    private object Host : HostContext {
        override val appVersion = "1.0"
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private fun connection(address: String) =
        """{"protocol":"http","address":"$address","port":32400,"uri":"http://$address:32400","local":true}"""

    private fun json(code: Int, body: String) = { request: Request ->
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }

    /** A source whose requests [answer] gives the reply to; it lists [connections] and has [values] on top. */
    private fun source(
        connections: List<String>,
        values: Map<String, String> = emptyMap(),
        answer: (Request) -> Response,
    ): PlexSource {
        val client = OkHttpClient.Builder().addInterceptor { chain -> answer(chain.request()) }.build()
        val config = SourceConfig(
            SourceId("den"), "plex", "Den",
            mapOf(
                PlexKeys.MACHINE_ID to "machine-1",
                PlexKeys.SERVER_TOKEN to "server",
                PlexKeys.CONNECTIONS to connections.joinToString(",", "[", "]"),
            ) + values,
        )
        return PlexSource(config, PlexHttp(client, Host), Host)
    }

    private val identity = """{"MediaContainer":{"machineIdentifier":"machine-1"}}"""
    private val films = """{"MediaContainer":{"size":1,"Directory":[{"key":"1","title":"Films","type":"movie"}]}}"""

    @Test
    fun anotherDeviceAtAHomeAddressIsNotTakenForTheServerNorGivenTheToken() = runTest {
        // Probes run at the same time: the list is synchronised.
        val asked = java.util.Collections.synchronizedList(mutableListOf<Request>())
        val source = source(listOf(connection("192.168.1.20"), connection("den.example.com"))) { request ->
            asked += request
            when {
                // Something else answers at the first address, as on another network.
                request.url.host == "192.168.1.20" && request.url.encodedPath == "/identity" ->
                    json(200, """{"MediaContainer":{"machineIdentifier":"someone-else"}}""")(request)
                request.url.host == "192.168.1.20" -> json(200, films)(request)
                request.url.encodedPath == "/identity" -> json(200, identity)(request)
                else -> json(200, films)(request)
            }
        }
        source.libraries()
        val libraryCall = asked.single { it.url.encodedPath == "/library/sections" }
        assertEquals("den.example.com", libraryCall.url.host)
        assertTrue(asked.filter { it.url.encodedPath == "/identity" }.all { it.header("X-Plex-Token") == null })
    }

    @Test
    fun anHttpsAddressIsCheckedWithTheTokenAPlainOneWithout() = runTest {
        val https = """{"protocol":"https","address":"192.168.1.20","port":32400,"uri":"https://den.example.com:32400","local":true}"""
        val asked = java.util.Collections.synchronizedList(mutableListOf<Request>())
        val source = source(listOf(https, connection("192.168.1.20"))) { request ->
            asked += request
            if (request.url.encodedPath == "/identity") json(200, identity)(request) else json(200, films)(request)
        }
        source.libraries()
        val probes = asked.filter { it.url.encodedPath == "/identity" }
        assertEquals("server", probes.single { it.url.scheme == "https" }.header("X-Plex-Token"))
        assertTrue(probes.filter { it.url.scheme == "http" }.all { it.header("X-Plex-Token") == null })
    }

    @Test
    fun aMalformedAdvertisedAddressDoesNotStopTheOthers() = runTest {
        val bad = """{"protocol":"http","address":"","port":0,"uri":"http://","local":true}"""
        val source = source(listOf(bad, connection("den.example.com"))) { request ->
            if (request.url.encodedPath == "/identity") json(200, identity)(request) else json(200, films)(request)
        }
        assertEquals(listOf("Films"), source.libraries().map { it.title })
    }

    @Test
    fun aSharedServerNeverGetsTheAccountToken() {
        val shared = PlexResource(name = "Friend's", clientIdentifier = "f", provides = "server", owned = false)
        val owned = PlexResource(name = "Den", clientIdentifier = "d", provides = "server", owned = true)
        assertNull(PlexAuth.serverToken(shared, "account"))
        assertEquals("own", PlexAuth.serverToken(shared.copy(accessToken = "own"), "account"))
        assertEquals("account", PlexAuth.serverToken(owned, "account"))
        assertEquals("account", PlexAuth.serverToken(owned.copy(accessToken = " "), "account"))
        assertNull(PlexAuth.serverToken(owned, ""))
    }

    @Test
    fun theTokenGoesOnlyToTheServersOwnAddress() {
        val base = "http://192.168.1.20:32400".toHttpUrl()
        assertEquals("server", PlexPlayback.signed(base, "/library/parts/1/file.mkv", "server")?.queryParameter("X-Plex-Token"))
        assertNull(PlexPlayback.signed(base, "https://media.example.com/file.mkv", "server")?.queryParameter("X-Plex-Token"))
        assertNull(PlexPlayback.signed(base, "http://192.168.1.20:8080/file.mkv", "server")?.queryParameter("X-Plex-Token"))
        assertNull(PlexPlayback.signed(base, "", "server"))
        assertNull(PlexPlayback.signed(base, " ", "server"))
    }

    @Test
    fun anExpiredAccountWhileFindingTheServerAsksToSignInAgain() = runTest {
        val source = source(listOf(connection("192.168.1.20")), mapOf(PlexKeys.ACCOUNT_TOKEN to "account")) { request ->
            when {
                request.url.host == "clients.plex.tv" -> json(401, "")(request)
                else -> json(503, "")(request)
            }
        }
        assertTrue(runCatching { source.libraries() }.exceptionOrNull() is SignInExpiredException)
    }

    @Test
    fun withoutATotalAFullPageAsksForTheNext() = runTest {
        val page = (1..PlexSource.PAGE_SIZE).joinToString(",") { """{"ratingKey":"$it","type":"movie","title":"T$it"}""" }
        val source = source(listOf(connection("192.168.1.20"))) { request ->
            if (request.url.encodedPath == "/identity") json(200, identity)(request)
            else json(200, """{"MediaContainer":{"size":${PlexSource.PAGE_SIZE},"Metadata":[$page]}}""")(request)
        }
        val first = source.browse(MediaRef(SourceId("den"), "1"), BrowseQuery(), null)
        assertTrue(first.nextCursor!!.startsWith("${PlexSource.PAGE_SIZE}/"))
        // This server ignores the start and sends the same page again: that is the end.
        val second = source.browse(MediaRef(SourceId("den"), "1"), BrowseQuery(), first.nextCursor)
        assertTrue(second.items.isEmpty())
        assertNull(second.nextCursor)
    }

    @Test
    fun theConversionIsStoppedWhenTheLastReportFails() = runTest {
        val sent = mutableListOf<Pair<String, Map<String, String>>>()
        val expired = SignInExpiredException("expired")
        val session = PlexPlaybackSession(
            url = "http://192.168.1.20:32400/x.m3u8", isTranscode = true, subtitles = emptyList(), startPositionMs = 0,
            ratingKey = "42", sessionId = "s",
            report = { path, params ->
                sent += path to params
                when (path) {
                    "/:/timeline" -> throw expired
                    else -> throw java.io.IOException("busy")
                }
            },
        )
        // The report's failure is the one heard, with the stop's kept beside it.
        val failure = runCatching { session.stop(1_000, 2_000) }.exceptionOrNull()
        assertTrue(failure === expired)
        assertTrue(failure!!.suppressed.single() is java.io.IOException)
        assertEquals(listOf("/:/timeline", "/video/:/transcode/universal/stop"), sent.map { it.first })
        assertEquals("s", sent[1].second["session"])
        // A progress report while playing is unaffected.
        sent.clear()
        runCatching { session.reportProgress(1_000, 2_000, PlayerState.PLAYING) }
        assertEquals(listOf("/:/timeline"), sent.map { it.first })
    }

    @Test
    fun anEpisodeWithoutASeasonNumberIsNotASpecial() {
        val leaves = listOf(
            PlexMetadata(ratingKey = "sp1", type = "episode", parentIndex = 0, index = 1),
            PlexMetadata(ratingKey = "e2", type = "episode", index = 2),
            PlexMetadata(ratingKey = "s1e1", type = "episode", parentIndex = 1, index = 1),
        )
        assertNull(PlexSource.neighbour(leaves, "sp1", 1))
        assertEquals("e2", PlexSource.neighbour(leaves, "s1e1", 1)?.ratingKey)
    }

    @Test
    fun emptyOrMalformedIdsAreSkippedAndNeverReplaceGoodOnes() {
        assertEquals(ExternalIds(), PlexMapper.externalIds(listOf("imdb://", "tvdb://-1", "tmdb://0")))
        assertEquals(ExternalIds(tmdb = 278), PlexMapper.externalIds(listOf("tmdb://278", "tmdb://bad")))
        assertEquals(ExternalIds(tmdb = 278, tvdb = 81189), PlexMapper.externalIds(listOf("tmdb://278", "tmdb://+7", "tvdb://81189", "tvdb://+1")))
        assertEquals(ExternalIds(imdb = "tt0111161"), PlexMapper.externalIds(listOf("imdb://tt0111161", "imdb://")))
    }
}
