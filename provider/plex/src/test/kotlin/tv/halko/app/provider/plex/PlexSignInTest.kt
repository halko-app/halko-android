// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.SourceConfig

/** A server token Plex no longer accepts is renewed from the account, or the viewer is asked to sign in again. */
class PlexSignInTest {
    private class Host : HostContext {
        override val appVersion = "1.0"
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        val saved = mutableListOf<Map<String, String>>()
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {
            saved += values
        }
    }

    private val connection = """{"protocol":"http","address":"192.168.1.20","port":32400,"uri":"http://192.168.1.20:32400","local":true}"""

    /**
     * A fake server that accepts only [accepted] as its token, and a fake account service that lists the server
     * with [listedToken], or answers [accountCode] when that isn't 200.
     */
    private fun source(host: Host, accepted: String, listedToken: String, accountCode: Int = 200): PlexSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val (code, body) = when {
                request.url.host == "clients.plex.tv" -> accountCode to
                    """[{"name":"Den","clientIdentifier":"machine-1","provides":"server","accessToken":"$listedToken","connections":[$connection]}]"""
                path == "/identity" -> 200 to """{"MediaContainer":{"machineIdentifier":"machine-1"}}"""
                request.header("X-Plex-Token") != accepted -> 401 to ""
                else -> 200 to """{"MediaContainer":{"size":1,"Directory":[{"key":"1","title":"Films","type":"movie"}]}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val config = SourceConfig(
            SourceId("den"), "plex", "Den",
            mapOf(
                PlexKeys.MACHINE_ID to "machine-1",
                PlexKeys.ACCOUNT_TOKEN to "account",
                PlexKeys.SERVER_TOKEN to "old-server",
                PlexKeys.CONNECTIONS to "[$connection]",
            ),
        )
        return PlexSource(config, PlexHttp(client, host), host)
    }

    @Test
    fun aChangedServerTokenIsRenewedSavedAndTheCallRetried() = runTest {
        val host = Host()
        val libraries = source(host, accepted = "new-server", listedToken = "new-server").libraries()
        assertEquals(listOf("Films"), libraries.map { it.title })
        assertEquals("new-server", host.saved.last()[PlexKeys.SERVER_TOKEN])
    }

    @Test
    fun aTokenStillRefusedAfterRenewalAsksToSignInAgain() = runTest {
        val e = failure { source(Host(), accepted = "none", listedToken = "new-server").libraries() }
        assertTrue("$e", e is SignInExpiredException && e.message!!.contains("sign-in for \"Den\" has expired"))
    }

    @Test
    fun anAccountPlexNoLongerAcceptsAsksToSignInAgain() = runTest {
        val e = failure { source(Host(), accepted = "none", listedToken = "x", accountCode = 401).libraries() }
        assertTrue("$e", e is SignInExpiredException)
    }

    @Test
    fun aTokenTheAccountCannotReplaceAsksToSignInAgain() = runTest {
        val e = failure { source(Host(), accepted = "none", listedToken = "old-server").libraries() }
        assertTrue("$e", e is SignInExpiredException)
    }

    private suspend fun failure(block: suspend () -> Unit): java.io.IOException = try {
        block()
        throw AssertionError("expected the call to fail")
    } catch (e: java.io.IOException) {
        e
    }
}
