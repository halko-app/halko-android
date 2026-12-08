// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCapabilitiesTest {

    private val video = setOf("h264", "hevc", "vp9", "mpeg2video")

    @Test
    fun aCodecWithoutATenBitProfileIsEightBitOnly() {
        val profiles = mapOf(
            "video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain),
            "video/x-vnd.on2.vp9" to setOf(CodecProfileLevel.VP9Profile0, CodecProfileLevel.VP9Profile2),
        )
        assertEquals(setOf("hevc"), DeviceCapabilities.eightBitOnly(video, profiles))
    }

    @Test
    fun anyTenBitProfileCoversTheCodec() {
        val profiles = mapOf(
            "video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain, CodecProfileLevel.HEVCProfileMain10HDR10),
            "video/x-vnd.on2.vp9" to setOf(CodecProfileLevel.VP9Profile2HDR),
        )
        assertEquals(emptySet<String>(), DeviceCapabilities.eightBitOnly(video, profiles))
    }

    @Test
    fun h264AndCodecsWithNoTenBitFormAreNeverLimited() {
        assertEquals(setOf("hevc", "vp9"), DeviceCapabilities.eightBitOnly(video, emptyMap()))
    }

    private val allTypes = setOf("video/avc", "video/hevc", "video/av01", "video/x-vnd.on2.vp9", "video/x-vnd.on2.vp8", "video/mpeg2")

    @Test
    fun av1AndVp9NeedAHardwareDecoder() {
        val softwareOnly = DeviceCapabilities.videoCodecs(allTypes, hardware = setOf("video/avc", "video/hevc"))
        assertEquals(setOf("h264", "hevc", "vp8", "mpeg2video"), softwareOnly)
        val hardwareAv1 = DeviceCapabilities.videoCodecs(allTypes, hardware = setOf("video/avc", "video/av01"))
        assertEquals(setOf("h264", "hevc", "av1", "vp8", "mpeg2video"), hardwareAv1)
        val everything = DeviceCapabilities.videoCodecs(allTypes, hardware = allTypes)
        assertEquals(setOf("h264", "hevc", "av1", "vp9", "vp8", "mpeg2video"), everything)
    }

    @Test
    fun otherCodecsStillCountSoftwareDecoders() {
        assertEquals(setOf("h264", "hevc", "vp8", "mpeg2video"), DeviceCapabilities.videoCodecs(allTypes, hardware = emptySet()))
        assertEquals(setOf("h264"), DeviceCapabilities.videoCodecs(emptySet(), hardware = emptySet()))
    }
}
