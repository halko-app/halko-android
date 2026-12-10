// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig

class SiloSecondAddressTest {
    private object Host : HostContext {
        override val appVersion = "1.0"
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private val sent = ArrayList<Request>()

    /** A Silo server whose profiles are [profiles]; null refuses the sign-in. */
    private fun factory(profiles: String?) = SiloSourceFactory(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request().also { sent += it }
            val (code, body) = when (request.url.encodedPath) {
                "/api/v2/system/info" -> 200 to """{"server_version":"1","api_major":2}"""
                "/api/v2/profiles" -> if (profiles == null) 401 to "{}" else 200 to profiles
                else -> 404 to "{}"
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody()).build()
        }.build(),
    )

    private val config = SourceConfig(
        id = SourceId("silo:192.168.1.20:8090:p1"),
        factoryKind = "silo",
        displayName = "Den",
        values = mapOf(
            SiloKeys.URL to "http://192.168.1.20:8090/",
            SiloKeys.ACCESS_TOKEN to "access",
            SiloKeys.REFRESH_TOKEN to "refresh",
            SiloKeys.PROFILE_ID to "p1",
        ),
    )

    @Test
    fun aServerWithTheProfileInUseIsTheSameOne() = runTest {
        assertEquals("https://den.example.com/", factory("""{"items":[{"id":"p1","name":"Alex"}]}""").secondAddress(config, "https://den.example.com", Host))
    }

    @Test
    fun anyOtherServerIsRefusedAndNeverSentTheRefreshToken() = runTest {
        for (profiles in listOf(null, """{"items":[{"id":"p2","name":"Sam"}]}""")) {
            val e = runCatching { factory(profiles).secondAddress(config, "https://den.example.com", Host) }.exceptionOrNull()
            assertTrue("$e", e is ProviderException)
        }
        assertTrue(sent.none { "refresh" in it.url.encodedPath })
    }
}
