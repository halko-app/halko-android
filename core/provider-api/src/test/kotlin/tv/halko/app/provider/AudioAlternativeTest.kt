// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioAlternativeTest {
    /** A TV or soundbar that takes Dolby Digital and Dolby Digital Plus as they are, but not TrueHD. */
    private val request = PlaybackRequest(
        videoCodecs = setOf("h264"),
        audioCodecs = setOf("aac", "ac3", "eac3", "dca"),
        containers = setOf("mkv"),
        supportsHdr = false,
        supportsDolbyVision = false,
        audioPassthrough = setOf("ac3", "eac3"),
        audioAvoided = setOf("truehd"),
    )

    @Test
    fun `a same-language Dolby track stands in for TrueHD, Dolby Digital Plus first`() {
        val tracks = listOf(
            AudioStreamInfo("truehd", "eng"),
            AudioStreamInfo("ac3", "eng"),
            AudioStreamInfo("eac3", "eng"),
        )
        assertEquals(2, request.passthroughAlternative(tracks, 0))
    }

    @Test
    fun `a track the viewer picked by hand is never swapped`() {
        val tracks = listOf(AudioStreamInfo("truehd", "eng"), AudioStreamInfo("ac3", "eng"))
        assertNull(request.copy(audioPicked = true).passthroughAlternative(tracks, 0))
    }

    @Test
    fun `a track in another language never stands in`() {
        val tracks = listOf(AudioStreamInfo("truehd", "eng"), AudioStreamInfo("eac3", "fra"))
        assertNull(request.passthroughAlternative(tracks, 0))
    }

    @Test
    fun `nothing changes when the chosen track already plays as it is`() {
        val tracks = listOf(AudioStreamInfo("eac3", "eng"), AudioStreamInfo("ac3", "eng"))
        assertNull(request.passthroughAlternative(tracks, 0))
    }

    @Test
    fun `nothing changes when no format is avoided`() {
        val tracks = listOf(AudioStreamInfo("truehd", "eng"), AudioStreamInfo("eac3", "eng"))
        assertNull(request.copy(audioAvoided = emptySet()).passthroughAlternative(tracks, 0))
    }

    @Test
    fun `untagged tracks match each other and case is ignored`() {
        val tracks = listOf(AudioStreamInfo("TrueHD", null), AudioStreamInfo("EAC3", null), AudioStreamInfo("ac3", "eng"))
        assertEquals(1, request.passthroughAlternative(tracks, 0))
    }

    @Test
    fun `a default outside the list finds nothing`() {
        assertNull(request.passthroughAlternative(listOf(AudioStreamInfo("truehd", "eng")), 3))
    }
}
