// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer

/**
 * Dolby Vision profile 7 (two layers, as on UHD discs) carries an HDR10 HEVC base layer. Media3 falls back to the base
 * layer for profiles 4, 8, 9 and 10 but not 7, so on a device whose Dolby Vision decoders don't list profile 7 (or that
 * has none) the picture is dropped or fails. There the track is played as plain HEVC: the decoder skips the enhancement
 * layer and the Dolby Vision data, and the base layer shows as HDR10.
 */
object DolbyVisionBaseLayer {

    /** The dual-layer profile number. */
    const val DUAL_LAYER = 7

    /** The profile number in a Dolby Vision codecs string ("dvhe.07.06" is 7), or null when there isn't one. */
    fun profile(codecs: String?): Int? {
        val parts = codecs?.trim()?.split('.') ?: return null
        if (parts.size < 2 || parts[0].lowercase() !in DOLBY_VISION_PREFIXES) return null
        return parts[1].toIntOrNull()
    }

    /**
     * True when a track of [mimeType] and [codecs] is profile 7 and none of the Dolby Vision decoders here lists it
     * ([decoderProfiles] holds their Android profile constants).
     */
    fun useBaseLayer(mimeType: String?, codecs: String?, decoderProfiles: Set<Int>): Boolean =
        mimeType == MimeTypes.VIDEO_DOLBY_VISION &&
            profile(codecs) == DUAL_LAYER &&
            CodecProfileLevel.DolbyVisionProfileDvheDtb !in decoderProfiles

    /** [format] as plain HEVC when [useBaseLayer] says so; otherwise [format] itself. */
    fun baseLayer(format: Format, decoderProfiles: Set<Int>): Format =
        if (useBaseLayer(format.sampleMimeType, format.codecs, decoderProfiles)) {
            // No codecs string: the Dolby Vision one would be read as the HEVC profile.
            format.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs(null).build()
        } else {
            format
        }

    private val DOLBY_VISION_PREFIXES = setOf("dvhe", "dvh1", "dvav", "dva1", "dav1")
}

/** Media3's video renderer, with Dolby Vision profile 7 played as its base layer where [DolbyVisionBaseLayer] says so. */
@UnstableApi
internal class BaseLayerVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val selector: MediaCodecSelector,
) : MediaCodecVideoRenderer(builder) {

    /** The profiles the Dolby Vision decoders here list, read once. */
    private val dolbyVisionProfiles: Set<Int> by lazy {
        runCatching {
            selector.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false)
                .flatMap { info -> info.capabilities?.profileLevels.orEmpty().map { it.profile } }
                .toSet()
        }.getOrDefault(emptySet())
    }

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int =
        super.supportsFormat(mediaCodecSelector, DolbyVisionBaseLayer.baseLayer(format, dolbyVisionProfiles))

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        formatHolder.format = formatHolder.format?.let { DolbyVisionBaseLayer.baseLayer(it, dolbyVisionProfiles) }
        return super.onInputFormatChanged(formatHolder)
    }

    companion object {
        /** Built with the same settings Media3's default renderers factory gives its video renderer. */
        fun build(
            context: Context,
            codecAdapterFactory: androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory,
            selector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: android.os.Handler,
            eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
            allowedJoiningTimeMs: Long,
        ) = BaseLayerVideoRenderer(
            MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(codecAdapterFactory)
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(allowedJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_FRAMES_TO_NOTIFY),
            selector,
        )

        /** Media3's own figure (DefaultRenderersFactory). */
        private const val MAX_DROPPED_FRAMES_TO_NOTIFY = 50
    }
}
