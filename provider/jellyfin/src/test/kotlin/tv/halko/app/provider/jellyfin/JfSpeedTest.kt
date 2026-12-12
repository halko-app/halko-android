// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext

class JfSpeedTest {
    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.8.0"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {}
    }

    private val sent = ArrayList<Request>()

    private fun http(code: Int = 200, bytes: (Int) -> Int = { it }) = JellyfinHttp(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request().also { sent += it }
            val size = request.url.queryParameter("Size")?.toInt() ?: 0
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("OK")
                .body(ByteArray(bytes(size)).toResponseBody("application/octet-stream".toMediaType())).build()
        }.build(),
        host,
        JfFlavour.JELLYFIN,
        "http://media.example.com:8096/".toHttpUrl(),
        token = "t",
    )

    @Test
    fun `a timed download asks the speed endpoint for that many bytes and reads them all`() = runBlocking {
        assertNotNull(http().timedDownload(500_000))
        assertEquals("/Playback/BitrateTest", sent.single().url.encodedPath)
        assertEquals("500000", sent.single().url.queryParameter("Size"))
    }

    @Test
    fun `a refused download is no reading`() = runBlocking {
        assertNull(http(code = 404).timedDownload(500_000))
    }

    @Test
    fun `an answer shorter than asked is no reading`() = runBlocking {
        // An empty answer in a few milliseconds would otherwise read as a connection of hundreds of megabits.
        assertNull(http(bytes = { 0 }).timedDownload(500_000))
        assertNull(http(bytes = { it / 2 }).timedDownload(500_000))
    }
}
