// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamBadgesTest {
    private fun video(w: Int, h: Int) = Format.Builder().setWidth(w).setHeight(h).setSampleMimeType(MimeTypes.VIDEO_H264).build()

    @Test fun resolutionUsesTheShortSide() {
        assertEquals("1080p", resolutionLabel(video(1920, 1080)))
        assertEquals("720p", resolutionLabel(video(1280, 720)))
        assertEquals("576p", resolutionLabel(video(720, 576)))
        assertEquals("4K", resolutionLabel(video(3840, 2160)))
        assertEquals("1080p", resolutionLabel(video(1080, 1920)))
        assertNull(resolutionLabel(Format.Builder().build()))
    }

    @Test fun codecNames() {
        assertEquals("H.264", codecLabel(video(1, 1)))
        assertEquals("E-AC-3", codecLabel(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).build()))
        assertEquals("MP2", codecLabel(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_MPEG_L2).build()))
        assertNull(codecLabel(Format.Builder().build()))
    }
}
