// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import android.view.Display.HdrCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import tv.halko.app.provider.HdrFormats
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

    private val hevcHdr10 = mapOf(
        "video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain to 1, CodecProfileLevel.HEVCProfileMain10HDR10 to 1),
    )

    @Test
    fun anUnknownDisplayGivesNoHdrFacts() {
        assertNull(DeviceCapabilities.hdrSupport(null, hevcHdr10))
    }

    @Test
    fun tenBitDecodersGiveHdr10AndHlgOnlyWhereTheDisplayHasThem() {
        val hdr = DeviceCapabilities.hdrSupport(setOf(HdrCapabilities.HDR_TYPE_HDR10), hevcHdr10)!!
        assertEquals(HdrFormats(hdr10 = true, hlg = true), hdr.decoders)
        assertEquals(HdrFormats(hdr10 = true), hdr.display)
        assertEquals(HdrFormats(hdr10 = true), hdr.output)
    }

    @Test
    fun eightBitDecodersGiveNoHdrEvenOnAnHdrDisplay() {
        val eightBit = mapOf("video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain to 1))
        val all = setOf(HdrCapabilities.HDR_TYPE_HDR10, HdrCapabilities.HDR_TYPE_HLG, HdrCapabilities.HDR_TYPE_HDR10_PLUS)
        assertEquals(HdrFormats(), DeviceCapabilities.hdrSupport(all, eightBit)!!.output)
    }

    @Test
    fun hdr10PlusNeedsAProfileThatNamesIt() {
        val types = setOf(HdrCapabilities.HDR_TYPE_HDR10, HdrCapabilities.HDR_TYPE_HDR10_PLUS)
        assertEquals(false, DeviceCapabilities.hdrSupport(types, hevcHdr10)!!.output.hdr10Plus)
        val plus = mapOf("video/x-vnd.on2.vp9" to setOf(CodecProfileLevel.VP9Profile2HDR10Plus to 1))
        assertEquals(true, DeviceCapabilities.hdrSupport(types, plus)!!.output.hdr10Plus)
    }

    @Test
    fun dolbyVisionProfilesAndLevelsComeFromTheDecoder() {
        val dv = hevcHdr10 + ("video/dolby-vision" to setOf(
            CodecProfileLevel.DolbyVisionProfileDvheStn to CodecProfileLevel.DolbyVisionLevelUhd60,
            CodecProfileLevel.DolbyVisionProfileDvheSt to CodecProfileLevel.DolbyVisionLevelUhd24,
            CodecProfileLevel.DolbyVisionProfileDvheSt to CodecProfileLevel.DolbyVisionLevelUhd60,
        ))
        val tv = DeviceCapabilities.hdrSupport(setOf(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10), dv)!!
        // dvhe.stn is profile 5, dvhe.st profile 8; UHD60 is level 9.
        assertEquals(mapOf(5 to 9, 8 to 9), tv.decoders.dolbyVision)
        assertEquals(mapOf(5 to 0, 8 to 0), tv.display.dolbyVision)
        assertEquals(mapOf(5 to 9, 8 to 9), tv.output.dolbyVision)
        // A Dolby Vision decoder on a display without it shows no Dolby Vision.
        val hdr10Tv = DeviceCapabilities.hdrSupport(setOf(HdrCapabilities.HDR_TYPE_HDR10), dv)!!
        assertEquals(emptyMap<Int, Int>(), hdr10Tv.output.dolbyVision)
        assertEquals(true, hdr10Tv.output.hdr10)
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
