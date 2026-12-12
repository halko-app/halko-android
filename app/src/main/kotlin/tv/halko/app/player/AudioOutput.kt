// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.content.Context
import android.os.Handler
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.text.TextOutput
import android.os.Looper
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegTextRenderer
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import tv.halko.app.provider.PlaybackRequest

/** Whether Dolby and DTS audio is sent as-is to the TV or receiver (passthrough) or decoded on this device. */
enum class AudioPassthrough(val label: String) {
    /** Pass through whatever the connected TV or receiver says it supports. */
    AUTO("Automatic"),
    /** For receivers that decode Dolby and DTS but don't report it over HDMI. */
    ON("Always (my receiver decodes Dolby and DTS)"),
    /** Decode everything here and send PCM, for TVs and soundbars that misreport what they handle. */
    OFF("Off (decode on this device)"),
}

/**
 * Audio formats this app can decode in software, and how audio reaches the TV.
 *
 * The device's own decoders (and passthrough) are always tried first; the FFmpeg decoders are the fallback for formats
 * the device can't play itself, which is the usual cause of "picture but no sound" on TV boxes and IPTV channels.
 */
@UnstableApi
object AudioOutput {
    private const val TAG = "AudioOutput"

    /** Formats we ask FFmpeg about, with the server-side codec names they map to. */
    private val FFMPEG_AUDIO = mapOf(
        MimeTypes.AUDIO_AC3 to "ac3",
        MimeTypes.AUDIO_E_AC3 to "eac3",
        MimeTypes.AUDIO_E_AC3_JOC to "eac3",
        MimeTypes.AUDIO_DTS to "dca",
        MimeTypes.AUDIO_DTS_HD to "dca",
        MimeTypes.AUDIO_TRUEHD to "truehd",
        MimeTypes.AUDIO_MPEG_L2 to "mp2",
    )

    /** Encodings forced on with [AudioPassthrough.ON], with the codec names servers use for them. */
    private val PASSTHROUGH = listOf(
        C.ENCODING_AC3 to "ac3",
        C.ENCODING_E_AC3 to "eac3",
        C.ENCODING_E_AC3_JOC to "eac3",
        C.ENCODING_DTS to "dca",
        C.ENCODING_DTS_HD to "dca",
        C.ENCODING_DOLBY_TRUEHD to "truehd",
    )

    private const val MAX_CHANNELS = 8

    /** Loading the native libraries can fail on unusual ABIs; then playback simply works as before. */
    val ffmpegAvailable: Boolean by lazy {
        runCatching { FfmpegLibrary.isAvailable() }
            .onFailure { e -> runCatching { Log.w(TAG, "FFmpeg decoders unavailable", e) } }
            .getOrDefault(false)
    }

    /** Server codec names FFmpeg can decode on this device. */
    fun softwareCodecs(): Set<String> {
        if (!ffmpegAvailable) return emptySet()
        return FFMPEG_AUDIO.filterKeys { runCatching { FfmpegLibrary.supportsFormat(it) }.getOrDefault(false) }.values.toSet()
    }

    /** Server codec names the TV or receiver takes as-is, so the server can leave them alone. */
    fun passthroughCodecs(context: Context, mode: AudioPassthrough): Set<String> {
        // The context-based lookup is the only way to ask the device; media3 marks it deprecated without a replacement.
        @Suppress("DEPRECATION")
        val caps by lazy { runCatching { AudioCapabilities.getCapabilities(context) }.getOrNull() }
        return passthroughCodecs(mode) { encoding -> caps?.supportsEncoding(encoding) == true }
    }

    /** [supports] answers whether the connected output takes an encoding as-is; only asked in [AudioPassthrough.AUTO]. */
    internal fun passthroughCodecs(mode: AudioPassthrough, supports: (Int) -> Boolean): Set<String> = when (mode) {
        AudioPassthrough.OFF -> emptySet()
        AudioPassthrough.ON -> PASSTHROUGH.map { it.second }.toSet()
        AudioPassthrough.AUTO -> PASSTHROUGH.filter { supports(it.first) }.map { it.second }.toSet()
    }

    /**
     * Server codec names decoded here only at a loss: in [AudioPassthrough.AUTO], an output that takes Dolby Digital
     * as it is but not TrueHD (a soundbar on ARC, typically) would get TrueHD decoded to PCM and folded down to two
     * channels. Better a Dolby track from the file, or the server's conversion to one. DTS-HD needs nothing: Media3
     * sends its DTS core to an output that takes DTS alone.
     */
    internal fun avoidedCodecs(mode: AudioPassthrough, supports: (Int) -> Boolean): Set<String> {
        if (mode != AudioPassthrough.AUTO || supports(C.ENCODING_DOLBY_TRUEHD)) return emptySet()
        return if (supports(C.ENCODING_E_AC3) || supports(C.ENCODING_AC3)) setOf("truehd") else emptySet()
    }

    /** [request] with its passthrough and avoided formats for the connected output and the user's setting. */
    fun forOutput(request: PlaybackRequest, context: Context, mode: AudioPassthrough): PlaybackRequest =
        forOutput(request, mode, supports(context))

    /** Whether this box's audio output takes an encoding as it is; asks the system once, when first needed. */
    fun supports(context: Context): (Int) -> Boolean {
        @Suppress("DEPRECATION") // As in passthroughCodecs.
        val caps by lazy { runCatching { AudioCapabilities.getCapabilities(context) }.getOrNull() }
        return { encoding -> caps?.supportsEncoding(encoding) == true }
    }

    /** As above, with [supports] answering for the output; safe to apply again for another setting. */
    internal fun forOutput(request: PlaybackRequest, mode: AudioPassthrough, supports: (Int) -> Boolean): PlaybackRequest {
        // A request that forbids converting would fail instead: there, decoding here still beats no sound.
        val avoided = if (request.allowTranscode) avoidedCodecs(mode, supports) else emptySet()
        return request.copy(
            audioCodecs = request.audioCodecs + request.audioAvoided - avoided,
            audioPassthrough = passthroughCodecs(mode, supports),
            audioAvoided = avoided,
        )
    }

    /** For Settings › About & updates: whether the extra decoders loaded on this device, and which build this is. */
    fun summary(): String {
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val ffmpeg = if (ffmpegAvailable) {
            "Dolby, DTS and MPEG-2 audio decoding built in (FFmpeg ${runCatching { FfmpegLibrary.getVersion() }.getOrNull() ?: ""})".replace(" ()", "")
        } else {
            "Device audio decoders only"
        }
        return listOf(abi, ffmpeg).filter { it.isNotBlank() }.joinToString(" · ")
    }

    @Suppress("DEPRECATION") // Forcing the list needs this constructor; media3 offers no other.
    internal fun forcedCapabilities(): AudioCapabilities =
        AudioCapabilities(intArrayOf(C.ENCODING_PCM_16BIT) + PASSTHROUGH.map { it.first }.distinct(), MAX_CHANNELS)
}

/**
 * Media3's default renderers plus the FFmpeg audio decoder as a fallback, with audio passthrough following the
 * user's setting. Used by both the media player and the live TV player.
 *
 * With [styledSubtitles], libass draws ASS / SSA tracks as authored (see [StyledSubtitles]; the player's media
 * sources must come from [StyledSubtitles.mediaSourceFactory] too).
 */
@UnstableApi
class HalkoRenderersFactory(
    context: Context,
    private val passthrough: AudioPassthrough,
    /** Audio and subtitle delays the viewer can change while playing; none when null. */
    private val offsets: SyncOffsets? = null,
    private val styledSubtitles: Boolean = false,
) : DefaultRenderersFactory(context) {

    /** The libass renderer as the player holds it (wrapped for the delays), once built. */
    private var assRenderer: Renderer? = null

    init {
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink? {
        val sink = baseAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams) ?: return null
        return offsets?.let { DelayedAudioSink(sink, it) } ?: sink
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val built = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener,
            allowedVideoJoiningTimeMs, built,
        )
        // Media3's video renderer, swapped for one that plays Dolby Vision profile 7 as HEVC where it has to.
        out += built.map {
            if (it !is androidx.media3.exoplayer.video.MediaCodecVideoRenderer) it
            else BaseLayerVideoRenderer.build(
                context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener,
                allowedVideoJoiningTimeMs,
            )
        }
    }

    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val built = ArrayList<Renderer>()
        // First, so it takes the ASS / SSA tracks left unparsed for it; it declines every other format.
        val ass = if (styledSubtitles) FfmpegTextRenderer(context, output, outputLooper).also { built += it } else null
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, built)
        val wrapped = if (offsets == null) built else built.map { DelayedTextRenderer(it, offsets) }
        assRenderer = ass?.let { wrapped[built.indexOf(it)] }
        out += wrapped
    }

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers = super.createRenderers(
            eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput,
        )
        val ass = assRenderer ?: return renderers
        // Libass draws at the picture's size on screen (up to 1080p); only the video renderer is told that size.
        return renderers.map { renderer ->
            if (renderer.trackType != C.TRACK_TYPE_VIDEO) renderer else object : ForwardingRenderer(renderer) {
                override fun handleMessage(messageType: Int, message: Any?) {
                    super.handleMessage(messageType, message)
                    if (messageType == Renderer.MSG_SET_VIDEO_OUTPUT_RESOLUTION) ass.handleMessage(messageType, message)
                }
            }
        }.toTypedArray()
    }

    private fun baseAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink? {
        if (passthrough == AudioPassthrough.AUTO) {
            return super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)
        }
        val capabilities = if (passthrough == AudioPassthrough.OFF) {
            AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES
        } else {
            AudioOutput.forcedCapabilities()
        }
        @Suppress("DEPRECATION") // Still the way to pin passthrough capabilities in Media3 1.11.
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioCapabilities(capabilities)
            .build()
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out,
        )
        // After the platform renderer, so device decoders and passthrough win whenever they can play the format.
        if (AudioOutput.ffmpegAvailable) out += FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
    }
}

/** Audio and subtitle delays, changed from the player's controls while playing. Positive values make them later. */
class SyncOffsets {
    @Volatile var audioMs: Long = 0
    @Volatile var subtitleMs: Long = 0
    /** Subtitle files timed on the title while the stream starts this far into it (a server remux). */
    @Volatile var sidecarShiftMs: Long = 0
}

/**
 * Delays (or advances) the sound against the picture. Video frames are timed from the audio clock, so reporting the
 * clock [SyncOffsets.audioMs] ahead shows each frame that much earlier than its sound is heard.
 */
@UnstableApi
private class DelayedAudioSink(sink: AudioSink, private val offsets: SyncOffsets) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        if (position == AudioSink.CURRENT_POSITION_NOT_SET) return position
        return (position + offsets.audioMs * 1000).coerceAtLeast(0)
    }
}

/** Shows subtitles [SyncOffsets.subtitleMs] later (or earlier, when negative) than the stream times them. */
@UnstableApi
private class DelayedTextRenderer(renderer: Renderer, private val offsets: SyncOffsets) : ForwardingRenderer(renderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - offsets.subtitleMs * 1000 + offsets.sidecarShiftMs * 1000, elapsedRealtimeUs)
    }
}
