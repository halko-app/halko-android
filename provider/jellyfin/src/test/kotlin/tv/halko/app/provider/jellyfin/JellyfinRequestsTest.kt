// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig
import java.io.IOException

class JellyfinRequestsTest {
    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.7.0"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {}
    }

    private val sent = ArrayList<Request>()

    /** A fake server: [answer] gives each request's status and body, or throws to act as an unreachable server. */
    private fun source(flavour: JfFlavour = JfFlavour.JELLYFIN, answer: (Request) -> Pair<Int, String> = { 204 to "" }): JellyfinSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request().also { sent += it }
            val (code, body) = answer(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val http = JellyfinHttp(client, host, flavour, "http://192.168.1.20:8096/".toHttpUrl(), token = "tok", userId = "u1", deviceId = "dev")
        return JellyfinSource(SourceConfig(SourceId("jellyfin:s1:u1"), "jellyfin", "Den", emptyMap()), http, host)
    }

    @Test fun `removing a server ends its session there`() = runTest {
        for (flavour in JfFlavour.entries) {
            sent.clear()
            source(flavour).signOut()
            val logout = sent.single()
            assertEquals("POST", logout.method)
            assertEquals("Sessions/Logout", logout.url.encodedPath.removePrefix("/").removePrefix("emby/"))
            val auth = logout.header("Authorization") ?: logout.header("X-Emby-Authorization")
            assertEquals(true, auth?.contains("Token=\"tok\""))
        }
    }

    @Test fun `signing out never fails, whatever the server does`() = runTest {
        source { 500 to "" }.signOut()
        source { throw IOException("unreachable") }.signOut()
    }

    @Test fun `play on a show only considers episodes that are on disk`() = runTest {
        for (flavour in JfFlavour.entries) {
            sent.clear()
            source(flavour) { 200 to """{"Items":[]}""" }.upNext(MediaRef(SourceId("jellyfin:s1:u1"), "show1"))
            val episodes = sent.single { it.url.encodedPath.endsWith("Shows/show1/Episodes") }.url
            assertEquals("false", episodes.queryParameter("IsMissing"))
            assertEquals("false", episodes.queryParameter("IsVirtualUnaired"))
        }
    }
}
