// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.provider.PlaybackRequest

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class OutputRequestTest {
    private val dolbyOnly = setOf(C.ENCODING_AC3, C.ENCODING_E_AC3)
    private val request = PlaybackRequest(
        videoCodecs = setOf("h264"),
        audioCodecs = setOf("aac", "ac3", "eac3", "truehd"),
        containers = setOf("mkv"),
        supportsHdr = false,
        supportsDolbyVision = false,
    )

    @Test
    fun `with conversion off, audio this box decodes is not avoided`() {
        val out = outputRequest(request, PlayerSettings(transcodeFallback = false), AudioPassthrough.AUTO) { it in dolbyOnly }
        assertTrue(out.audioAvoided.isEmpty())
        assertTrue("truehd" in out.audioCodecs)
    }

    @Test
    fun `with conversion on, TrueHD the output can't take is still avoided`() {
        val out = outputRequest(request, PlayerSettings(), AudioPassthrough.AUTO) { it in dolbyOnly }
        assertEquals(setOf("truehd"), out.audioAvoided)
    }

    @Test
    fun `the viewer's standing bitrate limit is in the request`() {
        assertEquals(8000, outputRequest(request, PlayerSettings(maxBitrateKbps = 8000), AudioPassthrough.OFF) { false }.maxBitrateKbps)
    }
}
