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
}
