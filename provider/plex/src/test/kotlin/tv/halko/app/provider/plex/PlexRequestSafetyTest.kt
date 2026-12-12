// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import java.io.IOException

/** Item ids and replies on their way to and from a Plex server. */
class PlexRequestSafetyTest {
    private val paths = mutableListOf<String>()
    private var reply = """{"MediaContainer":{"size":0}}"""

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        paths += request.url.encodedPath
        val body = if (request.url.encodedPath == "/identity") {
            """{"MediaContainer":{"machineIdentifier":"machine-1"}}"""
        } else {
            reply
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.8.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {}
    }

    private val den = SourceId("plex:den")

    private val plex = PlexSource(
        SourceConfig(
            den, PlexSourceFactory.KIND, "Den",
            mapOf(
                PlexKeys.MACHINE_ID to "machine-1",
                PlexKeys.SERVER_TOKEN to "example-token",
                PlexKeys.CONNECTIONS to """[{"protocol":"http","address":"192.168.1.20","port":32400,"uri":"http://192.168.1.20:32400","local":true}]""",
            ),
        ),
        PlexHttp(client, host),
        host,
    )

    @Test
    fun anItemIdCantSendARequestElsewhereOnTheServer() = runBlocking {
        val e = runCatching { plex.item(MediaRef(den, "../../:/scrobble?key=1&identifier=com.plexapp.plugins.library")) }.exceptionOrNull()
        assertTrue("$e", e is ProviderException)
        assertFalse(paths.any { "scrobble" in it })
    }

    @Test
    fun aReplyThatCantBeReadIsNotQuoted() = runBlocking {
        reply = """{"MediaContainer":"example-secret"}"""
        val e = runCatching { plex.children(MediaRef(den, "1")) }.exceptionOrNull()
        assertTrue("$e", e is IOException)
        assertEquals("Den sent a reply Halko can't read.", e!!.message)
        assertFalse("example-secret" in e.stackTraceToString())
    }
}
