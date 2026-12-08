// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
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
import tv.halko.app.provider.HdrFormats
import tv.halko.app.provider.HdrSupport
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

    private fun hdrOf(json: JsonObject): Triple<JsonObject?, JsonObject?, JsonObject> {
        val caps = json.getValue("client_capabilities").jsonObject["hdr_details"]?.jsonObject
        val output = json.getValue("client_playback_context").jsonObject.getValue("output").jsonObject
        return Triple(caps, output["hdr_details"]?.jsonObject, output.getValue("display").jsonObject)
    }

    private fun flags(hdr: JsonObject) = listOf("hdr10", "hdr10_plus", "hlg").filter { hdr.getValue(it).jsonPrimitive.boolean }

    private fun profiles(hdr: JsonObject) = hdr.getValue("dolby_vision_profiles").jsonArray.map { it.jsonPrimitive.int }

    @Test
    fun anHdrDisplaySendsTheDetailsSilosPlannerReads() {
        val decoders = HdrFormats(hdr10 = true, hdr10Plus = true, hlg = true, dolbyVision = mapOf(5 to 9, 8 to 9))
        val display = HdrFormats(hdr10 = true, hlg = true, dolbyVision = mapOf(5 to 0, 8 to 0))
        val json = encode(SiloPlaybackRequests.startBody("i", "1", "p", request.copy(hdr = HdrSupport(decoders, display)), null, host))
        val (caps, output, panel) = hdrOf(json)

        assertEquals(listOf("hdr10", "hdr10_plus", "hlg"), flags(caps!!))
        // The output is the decoders and the display together: no HDR10+ on a display without it.
        assertEquals(listOf("hdr10", "hlg"), flags(output!!))
        assertEquals(listOf(5, 8), profiles(output))
        val levels = output.getValue("dolby_vision_profile_levels").jsonArray.map {
            it.jsonObject.getValue("profile").jsonPrimitive.int to it.jsonObject.getValue("max_level").jsonPrimitive.int
        }
        assertEquals(listOf(5 to 9, 8 to 9), levels)

        assertEquals("exact", panel.getValue("hdr_evidence").jsonPrimitive.content)
        val types = panel.getValue("hdr_types").jsonObject
        assertEquals(listOf("hdr10", "hlg"), flags(types))
        assertEquals(listOf(5, 8), profiles(types))
        // The display reports no levels, so it bounds none (the server would refuse a level of 0).
        assertFalse("dolby_vision_profile_levels" in types)
    }

    /** Silo refuses a start whose output claims a range or profile the exact display record doesn't carry. */
    @Test
    fun theOutputNeverClaimsMoreThanTheDisplay() {
        val decoders = HdrFormats(hdr10 = true, hdr10Plus = true, hlg = true, dolbyVision = mapOf(5 to 9, 7 to 6, 8 to 9))
        val displays = listOf(
            HdrFormats(),
            HdrFormats(hdr10 = true),
            HdrFormats(hdr10Plus = true, dolbyVision = mapOf(8 to 0)),
            HdrFormats(hdr10 = true, hdr10Plus = true, hlg = true, dolbyVision = mapOf(5 to 0, 7 to 0, 8 to 0)),
        )
        for (display in displays) {
            val (_, output, panel) = hdrOf(encode(
                SiloPlaybackRequests.startBody("i", "1", "p", request.copy(hdr = HdrSupport(decoders, display)), null, host),
            ))
            val types = panel.getValue("hdr_types").jsonObject
            assertTrue(flags(types).containsAll(flags(output!!)))
            assertTrue(profiles(types).containsAll(profiles(output)))
        }
    }

    @Test
    fun anSdrDisplayIsReportedAsExactWithNoHdr() {
        val decoders = HdrFormats(hdr10 = true, hlg = true, dolbyVision = mapOf(8 to 9))
        val (caps, output, panel) = hdrOf(encode(
            SiloPlaybackRequests.startBody("i", "1", "p", request.copy(hdr = HdrSupport(decoders, HdrFormats())), null, host),
        ))
        assertEquals(listOf("hdr10", "hlg"), flags(caps!!))
        assertEquals(emptyList<String>(), flags(output!!))
        assertEquals(emptyList<Int>(), profiles(output))
        assertEquals("exact", panel.getValue("hdr_evidence").jsonPrimitive.content)
    }

    @Test
    fun anUnknownDisplayClaimsNoHdrOutput() {
        val (caps, output, panel) = hdrOf(encode(SiloPlaybackRequests.startBody("i", "1", "p", request.copy(hdr = null), null, host)))
        assertEquals(null, caps)
        assertEquals("unknown", panel.getValue("hdr_evidence").jsonPrimitive.content)
        assertFalse("hdr_types" in panel)
        // An empty record, so a server that predates the display record doesn't fall back to the decoders' facts.
        assertEquals(emptyList<String>(), flags(output!!))
        assertEquals(emptyList<Int>(), profiles(output))
    }

    /** Once one profile has a level, Silo refuses every profile without one, and only accepts levels 1 to 13. */
    @Test
    fun levelsAreSentOnlyWhenEveryProfileHasOne() {
        val partial = SiloPlaybackRequests.hdrDetails(HdrFormats(dolbyVision = mapOf(5 to 9, 8 to 0)))
        assertEquals(listOf(5, 8), partial.dolbyVisionProfiles)
        assertEquals(null, partial.dolbyVisionProfileLevels)
        val full = SiloPlaybackRequests.hdrDetails(HdrFormats(dolbyVision = mapOf(8 to 9, 5 to 6)))
        assertEquals(listOf(DolbyVisionLevel(5, 6), DolbyVisionLevel(8, 9)), full.dolbyVisionProfileLevels)
    }

    @Test
    fun trueHdTheOutputCantTakeIsLeftOutSoSiloConvertsIt() {
        val dolbyOut = request.copy(audioCodecs = setOf("aac", "ac3", "eac3"), audioPassthrough = setOf("ac3", "eac3"), audioAvoided = setOf("truehd"))
        val body = encode(SiloPlaybackRequests.startBody("inst-1", "42", "p1", dolbyOut, 0.0, host))
        val caps = body.getValue("client_capabilities").jsonObject.getValue("codecs_audio").jsonArray.map { it.jsonPrimitive.content }
        assertFalse("truehd" in caps)
        val hls = body.getValue("client_playback_context").jsonObject.getValue("deliveries").jsonObject.getValue("hls").jsonObject
        assertFalse("truehd" in hls.getValue("audio_decode_codecs").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("ac3", "eac3"), hls.getValue("audio_passthrough_codecs").jsonArray.map { it.jsonPrimitive.content })
    }
}
