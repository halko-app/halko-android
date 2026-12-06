// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext

/** How Halko tells a Silo server who it is. */
class SiloIdentityTest {
    private class Host(override val appVersion: String = "0.7.0-beta.8") : HostContext {
        override val clientId = "client-1"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private val sent = ArrayList<Request>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request().also { sent += it }
        val body = if (request.url.encodedPath.endsWith("/device/start")) {
            """{"device_code":"d","user_code":"48217730","verification_uri":"http://nas:8090/activate","expires_in":900,"interval":5}"""
        } else {
            "{}"
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test
    fun everyRequestNamesTheAppAndItsVersion() = runTest {
        SiloAuth(client, Host(), "http://nas:8090".toHttpUrl()).start()
        sent.forEach {
            assertEquals("Halko", it.header("X-Silo-Client"))
            assertEquals("0.7.0-beta.8", it.header("X-Silo-Client-Version"))
            assertEquals("Den TV", it.header("X-Silo-Device-Name"))
        }
    }

    @Test
    fun theSignInPageSaysItIsHalkoAndWhichDevice() = runTest {
        SiloAuth(client, Host(), "http://nas:8090".toHttpUrl()).start()
        val start = sent.single { it.url.encodedPath.endsWith("/device/start") }
        val body = Buffer().also { start.body!!.writeTo(it) }.readUtf8()
        assertEquals("Halko 0.7.0-beta.8 on Den TV", Json.parseToJsonElement(body).jsonObject["device_name"]!!.jsonPrimitive.content)
    }
}
