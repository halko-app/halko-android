// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.Replan
import tv.halko.app.provider.ServerRefusal

/** The parts of Silo's playback protocol about errors, lost connections, long pauses and signing out. */
class SiloProtocolRulesTest {

    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.8.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private class Answer(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

    private val requests = ArrayList<Triple<String, String, String?>>()

    private fun http(answer: (String) -> Answer, credentials: SiloCredentials? = null): SiloHttp {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += Triple(request.method, request.url.encodedPath, request.body?.let { b -> Buffer().also(b::writeTo).readUtf8() })
            val a = answer(request.url.encodedPath)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(a.code).message("x")
                .apply { a.headers.forEach { (k, v) -> addHeader(k, v) } }
                .body(a.body.toResponseBody("application/problem+json".toMediaType())).build()
        }.build()
        return SiloHttp(client, host, "http://192.168.1.20:8090".toHttpUrl(), credentials)
    }

    private fun problem(name: String, status: Int, detail: String = "Said by the server.") =
        Answer(status, """{"type":"https://example.com/problems/$name","title":"T","status":$status,"detail":"$detail"}""")

    private suspend fun refusal(answer: Answer): ServerRefusal {
        try {
            http({ answer }).send("POST", "/api/v2/playback/s1/progress", "{}")
        } catch (e: ServerRefusal) {
            return e
        }
        fail("no refusal")
        error("unreachable")
    }

    @Test
    fun `a problem body names why the server refused`() = runTest {
        val cases = mapOf(
            "playback_session_ended" to ServerRefusal.Kind.SESSION_ENDED,
            "playback_session_paused_timeout" to ServerRefusal.Kind.PAUSED_TOO_LONG,
            "client_upgrade_required" to ServerRefusal.Kind.UPDATE_NEEDED,
            "profile_verification_required" to ServerRefusal.Kind.PROFILE_PIN,
            "capability_disabled" to ServerRefusal.Kind.FEATURE_OFF,
            "something_new" to ServerRefusal.Kind.OTHER,
        )
        cases.forEach { (name, kind) ->
            val e = refusal(problem(name, 410))
            assertEquals(name, kind, e.kind)
            assertEquals("Said by the server.", e.detail)
        }
    }

    @Test
    fun `busy and failing servers are temporary and say how long to wait`() = runTest {
        val busy = refusal(Answer(429, "{}", mapOf("Retry-After" to "7")))
        assertTrue(busy.temporary)
        assertEquals(7_000L, busy.retryAfterMs)
        assertTrue(refusal(Answer(503, "<html>down</html>")).temporary)
        assertTrue(refusal(Answer(408, "")).temporary)
        assertFalse(refusal(Answer(404, "")).temporary)
    }

    private fun session(delivery: String, subtitle: String, answer: (String) -> Answer): SiloPlaybackSession {
        val request = PlaybackRequest(videoCodecs = setOf("h264"), audioCodecs = setOf("aac"), containers = setOf("mkv"), supportsHdr = false, supportsDolbyVision = false)
        val start = SiloPlaybackRequests.startBody("inst-1", "file-1", "p1", request, 0.0, host)
        val plan = SiloJson.decodeFromString(
            Plan.serializer(),
            """{"plan_id":"plan:1","plan_attempt_key":"v3:a","delivery":"$delivery","stream":{"url":"/s","protocol":"http"},"subtitle":$subtitle}""",
        )
        return SiloAttempt(http(answer), start, "s1", "42", emptyList()).session(plan)
    }

    private val playable = Answer(200, """{"outcome":"playable","playback_plan":{"plan_id":"plan:2","delivery":"original_http","stream":{"url":"/s2","protocol":"http"}}}""")

    private fun sent() = Json.parseToJsonElement(requests.last().third!!).jsonObject

    @Test
    fun `a lost connection asks for the same route again, keeping the subtitles on`() = runTest {
        val s = session("original_http", """{"mode":"sidecar","track_id":"x1","inventory":[{"track_id":"x1","combined_index":2}]}""") { playable }
        s.replan(Replan.Reconnect(65_000))
        assertEquals("track_change", sent().getValue("operation").jsonPrimitive.content)
        assertFalse("failure" in sent())
        assertEquals("x1", sent().getValue("selected_tracks").jsonObject.getValue("subtitle").jsonObject.getValue("id").jsonPrimitive.content)
        assertTrue(s.canReconnect)
    }

    @Test
    fun `a progressive remux reconnects by seeking`() = runTest {
        session("server_remux_progressive", """{"mode":"off"}""") { playable }.replan(Replan.Reconnect(1_000))
        assertEquals("seek_reanchor", sent().getValue("operation").jsonPrimitive.content)
    }

    @Test
    fun `Halko says it can leave a session ended for being paused`() = runTest {
        session("original_http", """{"mode":"off"}""") { playable }.replan(Replan.Seek(0))
        val features = sent().getValue("client_features").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("playback_plan_v3", "paused_timeout_v1"), features)
    }

    @Test
    fun `signing out revokes the login session and shrugs off an unreachable server`() = runTest {
        val credentials = SiloCredentials("access", "refresh", "p1", {})
        siloSignOut(http({ Answer(204, "") }, credentials))
        assertEquals("POST" to "/api/v2/auth/logout", requests.last().let { it.first to it.second })
        siloSignOut(http({ Answer(500, "") }, credentials)) // nothing thrown
    }
}
