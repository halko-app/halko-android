// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.SourceConfig

/** A server that has stopped answering fails a start in seconds, while browsing keeps the client's own limits. */
class PlexStartLimitTest {
    private val host = object : HostContext {
        override val appVersion = "1.0"
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private val connection = """{"protocol":"http","address":"192.168.1.20","port":32400,"uri":"http://192.168.1.20:32400","local":true}"""

    /** The whole-call limit each request to the server was sent with, by path. */
    private val limits = mutableMapOf<String, Int>()

    private val source: PlexSource by lazy {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            limits[request.url.encodedPath] = chain.call().timeout().timeoutNanos().let { (it / 1_000_000).toInt() }
            val body = when {
                request.url.encodedPath == "/identity" -> """{"MediaContainer":{"machineIdentifier":"machine-1"}}"""
                request.url.encodedPath.startsWith("/library/metadata/") -> """{"MediaContainer":{"size":0}}"""
                else -> """{"MediaContainer":{"size":1,"Directory":[{"key":"1","title":"Films","type":"movie"}]}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val config = SourceConfig(
            SourceId("den"), "plex", "Den",
            mapOf(
                PlexKeys.MACHINE_ID to "machine-1",
                PlexKeys.SERVER_TOKEN to "server",
                PlexKeys.CONNECTIONS to "[$connection]",
            ),
        )
        PlexSource(config, PlexHttp(client, host), host)
    }

    private val request = PlaybackRequest(
        videoCodecs = setOf("h264"), audioCodecs = setOf("aac"), containers = setOf("mp4"),
        supportsHdr = false, supportsDolbyVision = false,
    )

    @Test
    // runBlocking: the start's own limit runs on real time, as the request does.
    fun startingPlaybackGivesTheServerALimitedTimeToAnswer() = runBlocking {
        runCatching { source.startPlayback(MediaRef(SourceId("den"), "42"), request) }
        assertEquals(PlexSource.START_LIMIT_MS.toInt(), limits["/library/metadata/42"])
    }

    @Test
    fun browsingKeepsTheClientsOwnLimits() = runTest {
        source.libraries()
        assertEquals(0, limits["/library/sections"])
    }
}
