// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AudioOutputTest {

    @Test
    fun `off never claims passthrough`() {
        assertTrue(AudioOutput.passthroughCodecs(AudioPassthrough.OFF) { true }.isEmpty())
    }

    @Test
    fun `always claims Dolby and DTS whatever the output reports`() {
        assertEquals(setOf("ac3", "eac3", "dca", "truehd"), AudioOutput.passthroughCodecs(AudioPassthrough.ON) { false })
    }

    @Test
    fun `automatic follows what the TV or receiver reports`() {
        val reported = setOf(C.ENCODING_AC3, C.ENCODING_E_AC3)
        assertEquals(setOf("ac3", "eac3"), AudioOutput.passthroughCodecs(AudioPassthrough.AUTO) { it in reported })
    }

    private val dolbyOnly = setOf(C.ENCODING_AC3, C.ENCODING_E_AC3)
    private val base = tv.halko.app.provider.PlaybackRequest(
        videoCodecs = setOf("h264"),
        audioCodecs = setOf("aac", "ac3", "eac3", "dca", "truehd"),
        containers = setOf("mkv"),
        supportsHdr = false,
        supportsDolbyVision = false,
    )

    @Test
    fun `TrueHD is avoided when the output takes Dolby Digital but not TrueHD`() {
        assertEquals(setOf("truehd"), AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { it in dolbyOnly })
        assertEquals(setOf("truehd"), AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { it == C.ENCODING_AC3 })
        val request = AudioOutput.forOutput(base, AudioPassthrough.AUTO) { it in dolbyOnly }
        assertEquals(setOf("aac", "ac3", "eac3", "dca"), request.audioCodecs)
        assertEquals(setOf("ac3", "eac3"), request.audioPassthrough)
        assertEquals(setOf("truehd"), request.audioAvoided)
    }

    @Test
    fun `TrueHD stays when the output takes it, or takes no Dolby at all`() {
        val all = dolbyOnly + C.ENCODING_DOLBY_TRUEHD
        assertTrue(AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { it in all }.isEmpty())
        // TV speakers: everything is decoded here anyway, and a server conversion would gain nothing.
        assertTrue(AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { false }.isEmpty())
    }

    @Test
    fun `off and always keep today's decoding and passthrough`() {
        assertTrue(AudioOutput.avoidedCodecs(AudioPassthrough.OFF) { it in dolbyOnly }.isEmpty())
        assertTrue(AudioOutput.avoidedCodecs(AudioPassthrough.ON) { it in dolbyOnly }.isEmpty())
        assertEquals(base.audioCodecs, AudioOutput.forOutput(base, AudioPassthrough.OFF) { it in dolbyOnly }.audioCodecs)
    }

    @Test
    fun `DTS-HD on an output that takes only DTS is passed through as its core, not avoided`() {
        val dtsOnly = setOf(C.ENCODING_DTS)
        assertEquals(setOf("dca"), AudioOutput.passthroughCodecs(AudioPassthrough.AUTO) { it in dtsOnly })
        assertTrue(AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { it in dtsOnly }.isEmpty())
        assertEquals(setOf("truehd"), AudioOutput.avoidedCodecs(AudioPassthrough.AUTO) { it in dtsOnly + dolbyOnly })
    }

    @Test
    fun `a request worked out for one setting can be worked out again for another`() {
        val avoided = AudioOutput.forOutput(base, AudioPassthrough.AUTO) { it in dolbyOnly }
        val off = AudioOutput.forOutput(avoided, AudioPassthrough.OFF) { it in dolbyOnly }
        assertEquals(base.audioCodecs, off.audioCodecs)
        assertTrue(off.audioAvoided.isEmpty())
    }

    @Test
    fun `a request that forbids converting keeps decoding TrueHD here`() {
        val request = AudioOutput.forOutput(base.copy(allowTranscode = false), AudioPassthrough.AUTO) { it in dolbyOnly }
        assertTrue("truehd" in request.audioCodecs)
        assertTrue(request.audioAvoided.isEmpty())
    }

    @Test
    fun `missing native decoders leave the codec list alone`() {
        // Plain JVM tests can't load the FFmpeg libraries; that must degrade to "nothing extra", not a crash.
        assertTrue(AudioOutput.softwareCodecs().isEmpty())
    }
}
