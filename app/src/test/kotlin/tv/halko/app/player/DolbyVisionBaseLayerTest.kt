// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionBaseLayerTest {

    private val dv = MimeTypes.VIDEO_DOLBY_VISION
    private val profile7 = CodecProfileLevel.DolbyVisionProfileDvheDtb
    private val profile8 = CodecProfileLevel.DolbyVisionProfileDvheSt

    @Test
    fun `reads the profile from the codecs string`() {
        assertEquals(7, DolbyVisionBaseLayer.profile("dvhe.07.06"))
        assertEquals(8, DolbyVisionBaseLayer.profile("dvh1.08.09"))
        assertEquals(5, DolbyVisionBaseLayer.profile("DVHE.05"))
        assertNull(DolbyVisionBaseLayer.profile("hvc1.2.4.L153.B0"))
        assertNull(DolbyVisionBaseLayer.profile("dvhe"))
        assertNull(DolbyVisionBaseLayer.profile(null))
    }

    @Test
    fun `profile 7 goes to the HEVC decoders when no Dolby Vision decoder lists it`() {
        assertTrue(DolbyVisionBaseLayer.useBaseLayer(dv, "dvhe.07.06", emptySet()))
        assertTrue(DolbyVisionBaseLayer.useBaseLayer(dv, "dvhe.07.06", setOf(profile8)))
    }

    @Test
    fun `a decoder that lists profile 7 keeps Dolby Vision`() {
        assertFalse(DolbyVisionBaseLayer.useBaseLayer(dv, "dvhe.07.06", setOf(profile7, profile8)))
    }

    @Test
    fun `other profiles are left to Media3`() {
        assertFalse(DolbyVisionBaseLayer.useBaseLayer(dv, "dvhe.08.06", emptySet()))
        assertFalse(DolbyVisionBaseLayer.useBaseLayer(dv, "dvhe.05.06", emptySet()))
        assertFalse(DolbyVisionBaseLayer.useBaseLayer(dv, null, emptySet()))
        assertFalse(DolbyVisionBaseLayer.useBaseLayer(MimeTypes.VIDEO_H265, "dvhe.07.06", emptySet()))
    }

    @Test
    fun `the base layer format is plain HEVC with the same picture`() {
        val format = Format.Builder()
            .setSampleMimeType(dv)
            .setCodecs("dvhe.07.06")
            .setWidth(3840)
            .setHeight(2160)
            .setInitializationData(listOf(byteArrayOf(1, 2, 3)))
            .build()
        val base = DolbyVisionBaseLayer.baseLayer(format, emptySet())
        assertEquals(MimeTypes.VIDEO_H265, base.sampleMimeType)
        assertNull(base.codecs)
        assertEquals(3840, base.width)
        assertEquals(2160, base.height)
        assertEquals(format.initializationData, base.initializationData)
        assertSame(format, DolbyVisionBaseLayer.baseLayer(format, setOf(profile7)))
    }
}
