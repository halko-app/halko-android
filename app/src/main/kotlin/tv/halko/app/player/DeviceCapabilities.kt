// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.view.Display
import java.util.Locale
import tv.halko.app.provider.HdrFormats
import tv.halko.app.provider.HdrSupport
import tv.halko.app.provider.PlaybackRequest

/**
 * Describes what this device can play natively, in Plex/ffmpeg codec naming, so
 * servers can choose direct play and transcode only what is necessary.
 */
object DeviceCapabilities {

    /** Containers Media3's extractors handle. */
    private val CONTAINERS = setOf("mkv", "mp4", "m4v", "mov", "webm", "ts", "mpegts")

    /** Audio Media3 decodes in software or every Android device decodes. */
    private val BASE_AUDIO = setOf("aac", "mp3", "mp2", "opus", "flac", "vorbis", "pcm", "alac")

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun playbackRequest(
        context: Context,
        startPositionMs: Long? = null,
        passthrough: AudioPassthrough = AudioPassthrough.AUTO,
    ): PlaybackRequest {
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
        val decoders = infos
            .flatMap { it.supportedTypes.asList() }
            .map { it.lowercase(Locale.ROOT) }
            .toSet()
        // A software decoder listing Main 10 can't stand in for a hardware one without it: when a type has hardware
        // decoders, only theirs count.
        val hardware = if (android.os.Build.VERSION.SDK_INT >= 29) infos.filter { it.isHardwareAccelerated } else emptyList()
        val profileLevels = buildMap<String, MutableSet<Pair<Int, Int>>> {
            for (info in infos) for (type in info.supportedTypes) {
                if (android.os.Build.VERSION.SDK_INT >= 29 && !info.isHardwareAccelerated &&
                    hardware.any { h -> h.supportedTypes.any { it.equals(type, ignoreCase = true) } }
                ) continue
                val levels = runCatching { info.getCapabilitiesForType(type).profileLevels }.getOrNull() ?: continue
                getOrPut(type.lowercase(Locale.ROOT)) { mutableSetOf() }.addAll(levels.map { it.profile to it.level })
            }
        }
        val profiles = profileLevels.mapValues { (_, pairs) -> pairs.mapTo(mutableSetOf()) { it.first } }

        val hardwareTypes = infos.filter(::isHardware)
            .flatMap { it.supportedTypes.asList() }
            .map { it.lowercase(Locale.ROOT) }
            .toSet()
        val video = videoCodecs(decoders, hardwareTypes)
        val audio = buildSet {
            addAll(BASE_AUDIO)
            if ("audio/ac3" in decoders) add("ac3")
            if ("audio/eac3" in decoders) add("eac3")
            if ("audio/eac3-joc" in decoders) add("eac3")
            if ("audio/vnd.dts" in decoders) add("dca")
            if ("audio/true-hd" in decoders) add("truehd")
            // Formats the device lacks but the built-in FFmpeg decoders handle (Dolby, DTS, MPEG-2 audio).
            addAll(AudioOutput.softwareCodecs())
        }
        val displayHdr = hdrTypes(context)
        val hdrTypes = displayHdr.orEmpty()

        return PlaybackRequest(
            startPositionMs = startPositionMs,
            videoCodecs = video,
            eightBitOnly = eightBitOnly(video, profiles),
            audioCodecs = audio,
            audioPassthrough = AudioOutput.passthroughCodecs(context, passthrough),
            containers = CONTAINERS,
            supportsHdr = hdrTypes.any { it != Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION },
            supportsDolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes || "video/dolby-vision" in decoders,
            preferredAudioLanguage = Locale.getDefault().language,
            hdr = hdrSupport(displayHdr, profileLevels),
        )
    }

    private val HDR10_PLUS = mapOf(
        "video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain10HDR10Plus),
        "video/av01" to setOf(CodecProfileLevel.AV1ProfileMain10HDR10Plus),
        "video/x-vnd.on2.vp9" to setOf(CodecProfileLevel.VP9Profile2HDR10Plus, CodecProfileLevel.VP9Profile3HDR10Plus),
    )

    /**
     * The HDR formats the decoders handle and the display accepts, from each decoder type's (profile, level) pairs and
     * the display's HDR types ([Display.HdrCapabilities] constants). Null when the display's types are unknown, so no
     * HDR is claimed on a guess.
     *
     * HDR10 and HLG need a 10-bit profile in HEVC, AV1 or VP9; HDR10+ needs a profile that names it. Dolby Vision lists
     * each profile a Dolby Vision decoder offers with its highest level. The display reports Dolby Vision without
     * profiles; a display that takes it is given the decoders' profiles, with no level bound of its own.
     */
    internal fun hdrSupport(displayTypes: Set<Int>?, profileLevels: Map<String, Set<Pair<Int, Int>>>): HdrSupport? {
        displayTypes ?: return null
        val tenBit = TEN_BIT.values.any { (type, wanted) -> profileLevels[type].orEmpty().any { it.first in wanted } }
        val hdr10Plus = HDR10_PLUS.any { (type, wanted) -> profileLevels[type].orEmpty().any { it.first in wanted } }
        val dolbyVision = buildMap<Int, Int> {
            for ((profile, level) in profileLevels["video/dolby-vision"].orEmpty()) {
                val number = dolbyVisionNumber(profile, max = 10) ?: continue
                val levelNumber = dolbyVisionNumber(level, max = 12)?.plus(1) ?: 0
                put(number, maxOf(get(number) ?: 0, levelNumber))
            }
        }
        val decoders = HdrFormats(hdr10 = tenBit, hdr10Plus = hdr10Plus, hlg = tenBit, dolbyVision = dolbyVision)
        val display = HdrFormats(
            hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in displayTypes,
            hdr10Plus = Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in displayTypes,
            hlg = Display.HdrCapabilities.HDR_TYPE_HLG in displayTypes,
            dolbyVision = if (Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in displayTypes) dolbyVision.mapValues { 0 } else emptyMap(),
        )
        return HdrSupport(decoders = decoders, display = display)
    }

    /**
     * Android's Dolby Vision profile and level constants are single bits, in order: the bit's position is the profile
     * number (dvav.per is 0, dvhe.st is 8) and one less than the level number. Null for anything else.
     */
    private fun dolbyVisionNumber(bit: Int, max: Int): Int? =
        Integer.numberOfTrailingZeros(bit).takeIf { bit > 0 && Integer.bitCount(bit) == 1 && it <= max }

    /**
     * Codecs claimed only with a hardware decoder. Android ships software AV1 and VP9 decoders that keep up with small
     * pictures but stutter at 4K on a TV box's processor, with no error to fall back on, so a server converts these
     * instead when there's no hardware to decode them.
     */
    private val HARDWARE_ONLY = mapOf("av1" to "video/av01", "vp9" to "video/x-vnd.on2.vp9")

    /** The video codecs to claim, from the decoder types present ([decoders]) and those with a hardware decoder. */
    internal fun videoCodecs(decoders: Set<String>, hardware: Set<String>): Set<String> = buildSet {
        add("h264")
        if ("video/hevc" in decoders) add("hevc")
        for ((codec, type) in HARDWARE_ONLY) if (type in hardware) add(codec)
        if ("video/x-vnd.on2.vp8" in decoders) add("vp8")
        if ("video/mpeg2" in decoders) add("mpeg2video")
    }

    /**
     * Whether a decoder runs in hardware. Android 10 and later say so; before that, the platform's own software
     * decoders are known by their name prefixes, and a name outside the platform's "omx." and "c2." families is taken
     * as software.
     */
    private fun isHardware(info: MediaCodecInfo): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) return info.isHardwareAccelerated
        val name = info.name.lowercase(Locale.ROOT)
        val software = SOFTWARE_PREFIXES.any { name.startsWith(it) } || ".sw." in name ||
            !(name.startsWith("omx.") || name.startsWith("c2."))
        return !software
    }

    private val SOFTWARE_PREFIXES = listOf("omx.google.", "omx.ffmpeg.", "c2.android.", "c2.google.")

    /** The 10-bit profiles of each codec checked, by its Plex/ffmpeg name and decoder type. */
    private val TEN_BIT = mapOf(
        "hevc" to ("video/hevc" to setOf(
            CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain10HDR10, CodecProfileLevel.HEVCProfileMain10HDR10Plus,
        )),
        "av1" to ("video/av01" to setOf(
            CodecProfileLevel.AV1ProfileMain10, CodecProfileLevel.AV1ProfileMain10HDR10, CodecProfileLevel.AV1ProfileMain10HDR10Plus,
        )),
        "vp9" to ("video/x-vnd.on2.vp9" to setOf(
            CodecProfileLevel.VP9Profile2, CodecProfileLevel.VP9Profile3, CodecProfileLevel.VP9Profile2HDR,
            CodecProfileLevel.VP9Profile3HDR, CodecProfileLevel.VP9Profile2HDR10Plus, CodecProfileLevel.VP9Profile3HDR10Plus,
        )),
        // H.264 is left out: almost no device decodes High 10, and limiting it would convert ordinary files whose
        // bit depth a server doesn't know.
    )

    /**
     * The codecs in [video] that no decoder here offers a 10-bit profile for, from each decoder type's [profiles]. A
     * device with an HEVC decoder but no Main 10 profile would otherwise be sent 10-bit HEVC it can't decode.
     */
    internal fun eightBitOnly(video: Set<String>, profiles: Map<String, Set<Int>>): Set<String> =
        video.filterTo(mutableSetOf()) { codec ->
            val (type, tenBit) = TEN_BIT[codec] ?: return@filterTo false
            profiles[type].orEmpty().none { it in tenBit }
        }

    /** The display's HDR types; null when the platform can't say (no display, or no answer). */
    @Suppress("DEPRECATION") // Display.hdrCapabilities is the only API that works back to minSdk 28.
    private fun hdrTypes(context: Context): Set<Int>? {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        return runCatching { display?.hdrCapabilities?.supportedHdrTypes?.toSet() }.getOrNull()
    }
}
