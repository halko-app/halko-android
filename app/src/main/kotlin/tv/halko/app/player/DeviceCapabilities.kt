// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.view.Display
import java.util.Locale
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
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filterNot { it.isEncoder }
            .flatMap { it.supportedTypes.asList() }
            .map { it.lowercase(Locale.ROOT) }
            .toSet()

        val video = buildSet {
            add("h264")
            if ("video/hevc" in decoders) add("hevc")
            if ("video/av01" in decoders) add("av1")
            if ("video/x-vnd.on2.vp9" in decoders) add("vp9")
            if ("video/x-vnd.on2.vp8" in decoders) add("vp8")
            if ("video/mpeg2" in decoders) add("mpeg2video")
        }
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
        val hdrTypes = hdrTypes(context)

        return PlaybackRequest(
            startPositionMs = startPositionMs,
            videoCodecs = video,
            audioCodecs = audio,
            audioPassthrough = AudioOutput.passthroughCodecs(context, passthrough),
            containers = CONTAINERS,
            supportsHdr = hdrTypes.any { it != Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION },
            supportsDolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes || "video/dolby-vision" in decoders,
            preferredAudioLanguage = Locale.getDefault().language,
        )
    }

    @Suppress("DEPRECATION") // Display.hdrCapabilities is the only API that works back to minSdk 28.
    private fun hdrTypes(context: Context): Set<Int> {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
    }
}
