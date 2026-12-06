// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.provider.PlaybackRequest

class QualityPlanTest {
    private val request = PlaybackRequest(
        videoCodecs = setOf("h264"), audioCodecs = setOf("aac"), containers = setOf("mkv"),
        supportsHdr = false, supportsDolbyVision = false,
    )

    @Test fun `the defaults change nothing`() {
        assertEquals(request, QualityPlan.apply(request, PlayerSettings()))
    }

    @Test fun `a chosen quality sets the height`() {
        assertEquals(720, QualityPlan.apply(request, PlayerSettings(quality = 720)).maxHeight)
    }

    @Test fun `4K off holds the picture to 1080 lines`() {
        assertEquals(1080, QualityPlan.apply(request, PlayerSettings(allow4k = false)).maxHeight)
        assertEquals(1080, QualityPlan.apply(request, PlayerSettings(allow4k = false, quality = 2160)).maxHeight)
        assertEquals(480, QualityPlan.apply(request, PlayerSettings(allow4k = false, quality = 480)).maxHeight)
    }

    @Test fun `auto with 4K on has no height`() {
        assertNull(QualityPlan.maxHeight(PlayerSettings()))
    }

    @Test fun `the standing bitrate limit applies when nothing was picked for this play`() {
        assertEquals(8_000, QualityPlan.apply(request, PlayerSettings(maxBitrateKbps = 8_000)).maxBitrateKbps)
    }

    @Test fun `a bitrate picked for this play wins over the standing limit`() {
        val picked = request.copy(maxBitrateKbps = 4_000)
        assertEquals(4_000, QualityPlan.apply(picked, PlayerSettings(maxBitrateKbps = 8_000)).maxBitrateKbps)
    }

    @Test fun `the two switches turn direct play and converting off`() {
        val planned = QualityPlan.apply(request, PlayerSettings(directPlay = false, transcodeFallback = false))
        assertFalse(planned.allowDirectPlay)
        assertFalse(planned.allowTranscode)
    }

    @Test fun `a request that already forbids direct play stays that way`() {
        assertFalse(QualityPlan.apply(request.copy(allowDirectPlay = false), PlayerSettings()).allowDirectPlay)
    }

    @Test fun `labels read plainly`() {
        assertEquals("Auto", QualityPlan.heightLabel(0))
        assertEquals("4K", QualityPlan.heightLabel(2160))
        assertEquals("1080p", QualityPlan.heightLabel(1080))
        assertEquals("Auto", QualityPlan.upToLabel(0))
        assertEquals("Up to 1080p", QualityPlan.upToLabel(1080))
        assertEquals("Up to 4K", QualityPlan.upToLabel(2160))
        assertEquals("No limit", QualityPlan.bitrateLabel(0))
        assertEquals("12 Mbps", QualityPlan.bitrateLabel(12_000))
    }
}
