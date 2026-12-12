// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.CodeExpiredException
import tv.halko.app.provider.CodeSignIn
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import java.io.IOException

class JfQuickConnectTest {
    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.8.0"
        override val deviceName = "Den TV"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) {}
    }

    private val sent = ArrayList<Request>()
    private val bodies = ArrayList<String>()

    private val publicInfo = """{"ServerName":"Den","Version":"10.10.0","ProductName":"Jellyfin Server","Id":"srv1"}"""

    /** A fake server: [answer] gives (status, body) for "METHOD path" (no leading slash), or null for the usual answers. */
    private fun client(answer: (String, Request) -> Pair<Int, String>?): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request().also { sent += it }
        bodies += request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
        val key = request.method + " " + request.url.encodedPath.removePrefix("/")
        val (code, body) = answer(key, request) ?: when (key) {
            "GET System/Info/Public" -> 200 to publicInfo
            "GET QuickConnect/Enabled" -> 200 to "true"
            "POST QuickConnect/Initiate" -> 200 to """{"Secret":"sec-1","Code":"482915","Authenticated":false}"""
            else -> 404 to ""
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun signIn(flavour: JfFlavour = JfFlavour.JELLYFIN, answer: (String, Request) -> Pair<Int, String>? = { _, _ -> null }) =
        JellyfinSourceFactory(client(answer), flavour).codeSignIn(host)

    private val input = mapOf(JfKeys.URL to "192.168.1.20")

    @Test fun `only Jellyfin offers sign-in with a code`() {
        assertNotNull(signIn(JfFlavour.JELLYFIN))
        assertNull(signIn(JfFlavour.EMBY))
    }

    @Test fun `the set-up help mentions signing in with a code, for Jellyfin only`() {
        val jellyfin = JellyfinSourceFactory(OkHttpClient(), JfFlavour.JELLYFIN).setupHelp.steps
        assertEquals(1, jellyfin.count { "sign in with a code" in it })
        val emby = JellyfinSourceFactory(OkHttpClient(), JfFlavour.EMBY).setupHelp.steps
        assertTrue(emby.none { "code" in it || "Quick Connect" in it })
    }

    @Test fun `the form asks the server whether Quick Connect is on`() = runTest {
        assertEquals(true, signIn()!!.enabled(input))
        assertEquals(false, signIn { k, _ -> if (k == "GET QuickConnect/Enabled") 200 to "false" else null }!!.enabled(input))
        // A server too old to have it says "not found".
        assertEquals(false, signIn { k, _ -> if (k == "GET QuickConnect/Enabled") 404 to "" else null }!!.enabled(input))
    }

    @Test fun `the form can't tell when there is no address or no answer`() = runTest {
        assertNull(signIn()!!.enabled(emptyMap()))
        assertNull(signIn()!!.enabled(mapOf(JfKeys.URL to "  ")))
        assertNull(signIn { _, _ -> throw IOException("unreachable") }!!.enabled(input))
        // An Emby server at the address isn't Jellyfin.
        assertNull(signIn { k, _ -> if (k == "GET System/Info/Public") 200 to """{"ProductName":"Emby Server"}""" else null }!!.enabled(input))
    }

    @Test fun `starting asks the server for a code, with the usual headers and no token`() = runTest {
        val code = signIn()!!.auth(input).start()
        assertEquals("482915", code.userCode)
        assertEquals("http://192.168.1.20:8096/", code.verificationUrl)
        assertTrue(code.pollIntervalMs in 2_000L..10_000L)
        assertNotNull(code.instructions)
        assertTrue(code.instructions!!.contains("Quick Connect"))

        val initiate = sent.single { it.url.encodedPath.removePrefix("/") == "QuickConnect/Initiate" }
        assertEquals("POST", initiate.method)
        val auth = initiate.header("Authorization")!!
        assertTrue(auth.startsWith("MediaBrowser "))
        listOf("Client=\"Halko\"", "Device=\"Den TV\"", "DeviceId=\"halko-", "Version=\"0.8.0\"").forEach { assertTrue(auth, it in auth) }
        assertFalse(auth.contains("Token="))
    }

    @Test fun `the code lasts about ten minutes and is not renewed by itself`() = runTest {
        val auth = signIn()!!.auth(input)
        val before = System.currentTimeMillis()
        val code = auth.start()
        val life = code.expiresAtEpochMs - before
        assertTrue("$life", life in 9 * 60_000L..10 * 60_000L + 1_000L)
        assertFalse(auth.renewsExpiredCode)
    }

    @Test fun `signing in again by code keeps one device per install and server`() = runTest {
        fun deviceIdOf(url: String): String {
            sent.clear()
            val factory = JellyfinSourceFactory(client { _, _ -> null }, JfFlavour.JELLYFIN)
            runBlockingStart(factory, mapOf(JfKeys.URL to url))
            val auth = sent.single { it.url.encodedPath.removePrefix("/") == "QuickConnect/Initiate" }.header("Authorization")!!
            return Regex("DeviceId=\"([^\"]+)\"").find(auth)!!.groupValues[1]
        }
        val first = deviceIdOf("192.168.1.20")
        assertEquals(first, deviceIdOf("192.168.1.20"))
        assertTrue(first != deviceIdOf("192.168.1.20:8920"))
        // Not the id a password sign-in uses for any user, so a code sign-in never ends one of those sessions.
        assertTrue(first != JellyfinSourceFactory.deviceId(host.clientId, "http://192.168.1.20:8096/", ""))
    }

    @Test fun `each Halko profile signing in by code is its own device on the server`() = runTest {
        fun deviceIdFor(profile: String): String {
            sent.clear()
            val factory = JellyfinSourceFactory(client { _, _ -> null }, JfFlavour.JELLYFIN)
            runBlockingStart(factory, input + (CodeSignIn.PROFILE to profile))
            val auth = sent.single { it.url.encodedPath.removePrefix("/") == "QuickConnect/Initiate" }.header("Authorization")!!
            return Regex("DeviceId=\"([^\"]+)\"").find(auth)!!.groupValues[1]
        }
        val first = deviceIdFor("profile-a")
        assertEquals(first, deviceIdFor("profile-a"))
        assertTrue(first != deviceIdFor("profile-b"))
    }

    private fun runBlockingStart(factory: JellyfinSourceFactory, input: Map<String, String>) =
        kotlinx.coroutines.runBlocking { factory.codeSignIn(host)!!.auth(input).start() }

    @Test fun `an older server is asked for a code with GET`() = runTest {
        val code = signIn { k, _ ->
            when (k) {
                "POST QuickConnect/Initiate" -> 405 to ""
                "GET QuickConnect/Initiate" -> 200 to """{"Secret":"sec-1","Code":"111222"}"""
                else -> null
            }
        }!!.auth(input).start()
        assertEquals("111222", code.userCode)
    }

    @Test fun `a server with Quick Connect off says so in plain words`() = runTest {
        for (answer in listOf<(String, Request) -> Pair<Int, String>?>(
            { k, _ -> if (k == "GET QuickConnect/Enabled") 200 to "false" else null },
            { k, _ -> if (k == "POST QuickConnect/Initiate") 401 to "" else null },
        )) {
            try {
                signIn(answer = answer)!!.auth(input).start()
                fail("expected a refusal")
            } catch (e: ProviderException) {
                assertTrue(e.message!!, e.message!!.contains("Quick Connect is off"))
            }
        }
    }

    @Test fun `polling waits until the code is approved, then signs in and saves the server as a password would`() = runTest {
        var approved = false
        val auth = signIn { k, r ->
            when (k) {
                "GET QuickConnect/Connect" -> {
                    assertEquals("sec-1", r.url.queryParameter("secret"))
                    200 to """{"Secret":"sec-1","Code":"482915","Authenticated":$approved}"""
                }
                "POST Users/AuthenticateWithQuickConnect" ->
                    200 to """{"AccessToken":"tok-9","ServerId":"srv1","User":{"Id":"u7","Name":"Sam"}}"""
                else -> null
            }
        }!!.auth(input)
        val code = auth.start()
        assertNull(auth.poll(code))
        assertTrue(sent.none { it.url.encodedPath.removePrefix("/") == "Users/AuthenticateWithQuickConnect" })

        approved = true
        val config = auth.poll(code)!!.single()
        val authenticate = sent.indexOfFirst { it.url.encodedPath.removePrefix("/") == "Users/AuthenticateWithQuickConnect" }
        assertEquals("POST", sent[authenticate].method)
        assertEquals("""{"Secret":"sec-1"}""", bodies[authenticate])

        assertEquals(SourceId("jellyfin:srv1:u7"), config.id)
        assertEquals("jellyfin", config.factoryKind)
        assertEquals("Den", config.displayName)
        assertEquals("http://192.168.1.20:8096/", config.values[JfKeys.URL])
        assertEquals("tok-9", config.values[JfKeys.TOKEN])
        assertEquals("u7", config.values[JfKeys.USER_ID])
        assertEquals("Sam", config.values[JfKeys.USER_NAME])
        assertEquals("srv1", config.values[JfKeys.SERVER_ID])
        assertEquals("Den", config.values[tv.halko.app.provider.SourceKeys.SERVER_NAME])
        // The session is the one the code was asked for, so the saved device id is that one.
        val initiateAuth = sent.first { it.url.encodedPath.removePrefix("/") == "QuickConnect/Initiate" }.header("Authorization")!!
        assertTrue(initiateAuth.contains("DeviceId=\"${config.values[JfKeys.DEVICE_ID]}\""))
        assertEquals(null, config.values[JfKeys.PASSWORD])
    }

    @Test fun `the saved server has the same fields as one signed in with a password`() = runTest {
        val factory = JellyfinSourceFactory(
            client { k, _ ->
                when (k) {
                    "POST Users/AuthenticateByName" -> 200 to """{"AccessToken":"tok-1","ServerId":"srv1","User":{"Id":"u7","Name":"Sam"}}"""
                    "GET QuickConnect/Connect" -> 200 to """{"Secret":"sec-1","Authenticated":true}"""
                    "POST Users/AuthenticateWithQuickConnect" -> 200 to """{"AccessToken":"tok-2","ServerId":"srv1","User":{"Id":"u7","Name":"Sam"}}"""
                    else -> null
                }
            },
            JfFlavour.JELLYFIN,
        )
        val byPassword = factory.configure(input + (JfKeys.USERNAME to "Sam"), host).single()
        val auth = factory.codeSignIn(host)!!.auth(input)
        val byCode = auth.poll(auth.start())!!.single()
        assertEquals(byPassword.id, byCode.id)
        assertEquals(byPassword.displayName, byCode.displayName)
        assertEquals(byPassword.values.keys, byCode.values.keys)
    }

    @Test fun `an expired or unknown code ends the sign-in`() = runTest {
        val auth = signIn { k, _ -> if (k == "GET QuickConnect/Connect") 404 to "" else null }!!.auth(input)
        val code = auth.start()
        try {
            auth.poll(code)
            fail("expected the code to have expired")
        } catch (e: CodeExpiredException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test fun `a refused sign-in after approval is reported in plain words`() = runTest {
        val auth = signIn { k, _ ->
            when (k) {
                "GET QuickConnect/Connect" -> 200 to """{"Secret":"sec-1","Authenticated":true}"""
                "POST Users/AuthenticateWithQuickConnect" -> 401 to ""
                else -> null
            }
        }!!.auth(input)
        try {
            auth.poll(auth.start())
            fail("expected a refusal")
        } catch (e: ProviderException) {
            assertFalse(e.message!!.contains("HTTP"))
        }
    }

    @Test fun `a dropped connection while polling is left to the caller to wait out`() = runTest {
        val auth = signIn { k, _ -> if (k == "GET QuickConnect/Connect") throw IOException("dropped") else null }!!.auth(input)
        val code = auth.start()
        try {
            auth.poll(code)
            fail("expected the IOException")
        } catch (e: ProviderException) {
            fail("a dropped connection isn't a refusal")
        } catch (e: IOException) {
            // PollDrops in the app counts these.
        }
    }

    @Test fun `a refused poll ends the sign-in at once, not as a dropped connection`() = runTest {
        for (status in listOf(400, 403)) {
            val auth = signIn { k, _ -> if (k == "GET QuickConnect/Connect") status to "" else null }!!.auth(input)
            val code = auth.start()
            try {
                auth.poll(code)
                fail("expected a refusal")
            } catch (e: CodeExpiredException) {
                fail("a refusal isn't an expired code")
            } catch (e: ProviderException) {
                assertFalse(e.message!!.contains("HTTP"))
            }
        }
    }
}
