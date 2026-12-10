// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import java.net.ConnectException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig

class JfSecondAddressTest {
    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private val sent = ArrayList<Request>()

    private fun factory(id: String?) = JellyfinSourceFactory(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request().also { sent += it }
            if (id == null) throw ConnectException("Failed to connect")
            val found = request.url.encodedPath == "/System/Info/Public"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (found) 200 else 404).message("")
                .body("""{"Id":"$id","ProductName":"Jellyfin Server"}""".toResponseBody()).build()
        }.build(),
        JfFlavour.JELLYFIN,
    )

    private val config = SourceConfig(
        id = SourceId("jellyfin:den:u"),
        factoryKind = "jellyfin",
        displayName = "Den",
        values = mapOf(JfKeys.URL to "http://192.168.1.20:8096/", JfKeys.TOKEN to "secret-token", JfKeys.USER_ID to "u", JfKeys.SERVER_ID to "den"),
    )

    @Test
    fun theSameServerIsSavedAtTheAddressItAnsweredAt() = runTest {
        assertEquals("https://den.example.com/", factory("den").secondAddress(config, "https://den.example.com/web/index.html#/home", Host))
    }

    @Test
    fun anotherServerOrNoneIsRefusedInPlainWords() = runTest {
        for ((id, words) in listOf("loft" to "different Jellyfin server", null to "Can't reach")) {
            val e = runCatching { factory(id).secondAddress(config, "https://den.example.com", Host) }.exceptionOrNull()
            assertTrue("$e", e is ProviderException && words in e.message.orEmpty())
        }
    }

    @Test
    fun whoIsThereIsAskedWithoutTheSignIn() = runTest {
        assertTrue(factory("den").isAt(config, "https://den.example.com/", Host))
        assertFalse(factory("loft").isAt(config, "https://den.example.com/", Host))
        assertFalse(factory(null).isAt(config, "https://den.example.com/", Host))
        assertTrue(sent.none { r -> r.headers.any { "secret-token" in it.second } })
    }
}
