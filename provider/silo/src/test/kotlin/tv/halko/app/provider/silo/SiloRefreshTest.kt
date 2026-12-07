// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException

/** What a failed session refresh tells the viewer: only a refused refresh means signing in again. */
class SiloRefreshTest {
    private object Host : HostContext {
        override val appVersion = "1.0"
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    /** Every read answers 401 (the access token has run out); the refresh answers [refreshCode]. */
    private fun http(refreshCode: Int): SiloHttp {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val code = if (request.url.encodedPath.endsWith("/auth/refresh")) refreshCode else 401
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body("{}".toResponseBody("application/json".toMediaType())).build()
        }.build()
        val credentials = SiloCredentials("old-access", "old-refresh", profileId = null, onRotate = {})
        return SiloHttp(client, Host, "http://192.168.1.20:8090".toHttpUrl(), credentials)
    }

    private suspend fun failure(refreshCode: Int): java.io.IOException = try {
        http(refreshCode).send("GET", "/api/v2/home/sections")
        fail("expected the call to fail")
        throw AssertionError()
    } catch (e: java.io.IOException) {
        e
    }

    @Test
    fun aBusyServerDuringRefreshIsATemporaryFailureNotAnExpiredSignIn() = runTest {
        for (code in listOf(429, 502, 503)) {
            val e = failure(code)
            assertTrue("$code: ${e.message}", e is SiloHttpException && e.code == code && e.temporary)
            assertFalse("$code: ${e.message}", e.message.orEmpty().contains("expired"))
        }
    }

    @Test
    fun aRefusedRefreshAsksToSignInAgain() = runTest {
        for (code in listOf(400, 401, 403)) {
            val e = failure(code)
            assertTrue("$code: ${e.message}", e.message.orEmpty().contains("expired"))
            assertEquals(ProviderException::class.java, e::class.java)
        }
    }
}
