// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.PlaybackRequest

class SiloPlaybackTest {

    private val host = object : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
    }

    private val request = PlaybackRequest(
        videoCodecs = setOf("h264", "hevc"),
        audioCodecs = setOf("aac", "dca"),
        containers = setOf("mkv", "mp4"),
        supportsHdr = true,
        supportsDolbyVision = false,
    )

    private fun encode(body: StartBody): JsonObject =
        Json.parseToJsonElement(SiloJson.encodeToString(StartBody.serializer(), body)).jsonObject

    @Test
    fun aHeightLimitAndDirectPlayOffReachThePlan() {
        val plain = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request, 0.0, host))
        assertEquals("auto", plain.getValue("quality_preference").jsonPrimitive.content)
        assertTrue("original_http" in plain.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject)

        val limited = encode(
            SiloPlaybackRequests.startBody("inst-1", "42", "p1", request.copy(maxHeight = 720, allowDirectPlay = false), 0.0, host),
        )
        assertEquals("720p", limited.getValue("quality_preference").jsonPrimitive.content)
        val deliveries = limited.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject
        assertFalse("original_http" in deliveries)
        assertTrue("hls" in deliveries)
    }

    private fun subtitles(body: JsonObject, delivery: String): JsonObject =
        body.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject
            .getValue(delivery).jsonObject.getValue("subtitles").jsonObject

    private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.content.toBooleanStrict()

    @Test
    fun assStylingIsClaimedOnlyWhenThePlayerDrawsIt() {
        val plain = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request, 0.0, host))
        for (delivery in listOf("original_http", "progressive", "hls")) {
            assertFalse(subtitles(plain, delivery).flag("ass_styling"))
            assertFalse(subtitles(plain, delivery).flag("font_attachments"))
        }

        val styled = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request.copy(assStyling = true), 0.0, host))
        for (delivery in listOf("original_http", "progressive", "hls")) {
            assertTrue(subtitles(styled, delivery).flag("ass_styling"))
        }
        // Only a file read as it is carries its attached fonts to the player.
        assertTrue(subtitles(styled, "original_http").flag("font_attachments"))
        assertFalse(subtitles(styled, "progressive").flag("font_attachments"))
        assertFalse(subtitles(styled, "hls").flag("font_attachments"))
        // Text conversion stays allowed when styling can't be kept.
        assertEquals("compatible", styled.getValue("subtitle_fidelity_preference").jsonPrimitive.content)
    }

    @Test
    fun startBodyCarriesTheFinalizedV3Shape() {
        val json = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request, 90.0, host))

        // Fields the server requires to accept a v3 start (422 otherwise).
        for (key in listOf(
            "installation_id", "protocol_version", "client_features", "file_id", "profile_id",
            "playback_attempt_id", "quality_preference", "subtitle_fidelity_preference",
            "client_capabilities", "client_playback_context",
        )) {
            assertTrue("missing $key", key in json)
        }
        assertEquals(3, json.getValue("protocol_version").jsonPrimitive.int)
        val caps = json.getValue("client_capabilities").jsonObject
        assertEquals("platform_attested", caps.getValue("video_evidence").jsonPrimitive.content)
        assertTrue(caps.getValue("codecs_audio").jsonArray.map { it.jsonPrimitive.content }.containsAll(listOf("dca", "dts")))
        val context = json.getValue("client_playback_context").jsonObject
        assertEquals("tv", context.getValue("form_factor").jsonPrimitive.content)
        assertEquals(setOf("original_http", "progressive", "hls"), context.getValue("deliveries").jsonObject.keys)
        val original = context.getValue("deliveries").jsonObject.getValue("original_http").jsonObject
        for (key in listOf("enabled", "supported_on_device", "containers", "video_codecs", "audio_decode_codecs",
            "audio_passthrough_codecs", "subtitles", "features", "auth_header_refresh", "validated_claims", "transformations")) {
            assertTrue("delivery missing $key", key in original)
        }
        assertEquals(90.0, json.getValue("start_position").jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test
    fun transcodeFallbackOffersOnlyHls() {
        val json = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request.copy(containers = emptySet()), null, host))
        val deliveries = json.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject
        assertEquals(setOf("hls"), deliveries.keys)
        assertFalse("start_position" in json)
    }

    /**
     * Mirrors Silo's deliverySupportsPlanV3: an HLS plan's stream container is always "hls", and a
     * transcode outputs H.264 (or HEVC) with AAC. If any of these is missing the server refuses with
     * "The HLS delivery cannot decode the planned transcode recipe."
     */
    @Test
    fun hlsDeliveryAcceptsSilosHlsPlans() {
        for (containers in listOf(request.containers, emptySet())) {
            val json = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request.copy(containers = containers), null, host))
            val hls = json.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject.getValue("hls").jsonObject
            fun list(key: String) = hls.getValue(key).jsonArray.map { it.jsonPrimitive.content }
            assertEquals(listOf("hls"), list("containers"))
            assertTrue(list("video_codecs").contains("h264"))
            assertTrue(list("audio_decode_codecs").contains("aac"))
        }
    }

    @Test
    fun directPlayAcceptsMatroskaUnderEitherName() {
        val json = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", request, null, host))
        val original = json.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject.getValue("original_http").jsonObject
        val containers = original.getValue("containers").jsonArray.map { it.jsonPrimitive.content }
        assertTrue(containers.containsAll(listOf("mkv", "matroska", "mp4")))
    }

    @Test
    fun attemptIdsAreUnique() {
        val a = SiloPlaybackRequests.startBody("i", "1", "p", request, null, host)
        val b = SiloPlaybackRequests.startBody("i", "1", "p", request, null, host)
        assertTrue(a.playbackAttemptId != b.playbackAttemptId)
    }

    @Test
    fun decisionParsesPlayablePlan() {
        val json = """
            {"protocol_version":3,"server_features":[],"outcome":"playable","session_id":"s1",
             "playback_plan":{"protocol_version":3,"plan_id":"plan:1","plan_attempt_key":"v3:1","delivery":"server_remux_hls",
               "stream":{"url":"/playback/transcode/s1/master.m3u8?st=abc","protocol":"hls","headers":{},"header_refresh":"none"},
               "timeline":{"source_start_seconds":600,"stream_origin_seconds":600,"player_start_seconds":0,
                 "timeline_offset_seconds":600,"can_seek_anywhere":false,"seek_restoration":"replan"}}}
        """.trimIndent()
        val decision = SiloJson.decodeFromString(Decision.serializer(), json)
        assertEquals("playable", decision.outcome)
        assertEquals("hls", decision.playbackPlan!!.stream.protocol)
        assertEquals(600.0, decision.playbackPlan!!.timeline.timelineOffsetSeconds, 0.0)

        val http = SiloHttp(OkHttpClient(), host, "http://nas:8090".toHttpUrl())
        assertEquals("http://nas:8090/api/v2/playback/transcode/s1/master.m3u8?st=abc", http.absolute(decision.playbackPlan!!.stream.url))
        assertEquals("http://nas:8090/api/v2/stream/s1", http.absolute("/api/v2/stream/s1"))
        assertEquals("https://node.example/x", http.absolute("https://node.example/x"))
    }
}
