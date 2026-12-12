// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import tv.halko.app.provider.AudioStreamInfo
import tv.halko.app.provider.Chapter
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.SeekPreviews
import tv.halko.app.provider.SubtitlePreference
import tv.halko.app.provider.SubtitleTrack
import tv.halko.app.provider.passthroughAlternative
import tv.halko.app.provider.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What the device can play, in the servers' DeviceProfile terms, and the pieces of a playback session (subtitles,
 * markers, chapters, seek previews). Codec names arrive in ffmpeg / Plex naming and are widened to the servers'.
 */
internal object JellyfinPlayback {
    /**
     * The user's subtitle settings as the player's rules. Smart is "only when needed": subtitles in the user's language
     * when the audio isn't, nothing when it is. Only forced shows the audio language's forced track. Default leaves the
     * choice to the file's own flags, so it gives no preference.
     */
    fun subtitlePreference(config: JfUserConfiguration?): SubtitlePreference? {
        config ?: return null
        val language = config.subtitleLanguage?.takeIf { it.isNotBlank() }
        return when (config.subtitleMode?.lowercase()) {
            "smart" -> SubtitlePreference(SubtitlePreference.Mode.AUTO, language)
            "always" -> SubtitlePreference(SubtitlePreference.Mode.ALWAYS, language)
            "onlyforced" -> SubtitlePreference(SubtitlePreference.Mode.OFF, language)
            "none" -> SubtitlePreference(SubtitlePreference.Mode.OFF, language, showForced = false)
            else -> null
        }
    }


    private const val DEFAULT_MAX_BPS = 120_000_000

    /** Bitrate for a picture re-encode when no quality is chosen: 1080p-class, light enough for a NAS. */
    const val TRANSCODE_KBPS = 20_000

    /**
     * True when the server's transcode re-encodes the picture rather than copying it (only the audio or the
     * container changing). Both servers list why in the URL's TranscodeReasons.
     */
    fun reencodesVideo(source: JfMediaSource): Boolean {
        val url = source.transcodingUrl ?: return false
        if (source.supportsDirectPlay || source.supportsDirectStream) return false
        val reasons = Regex("[?&]TranscodeReasons=([^&]*)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()
        if (reasons.isEmpty()) return !url.contains("VideoCodec=copy", ignoreCase = true)
        return reasons.split(',').any { r ->
            r.startsWith("Video", ignoreCase = true) || r.startsWith("Refframes", ignoreCase = true) ||
                r.startsWith("Anamorphic", ignoreCase = true) || r.startsWith("Interlaced", ignoreCase = true) ||
                r.equals("ContainerBitrateExceedsLimit", ignoreCase = true)
        }
    }

    fun containers(request: PlaybackRequest): List<String> = request.containers.flatMap { c ->
        when (c.lowercase()) {
            "mkv", "matroska" -> listOf("mkv", "webm")
            "mp4" -> listOf("mp4", "m4v", "mov")
            "ts", "mpegts" -> listOf("ts", "mpegts", "m2ts")
            else -> listOf(c.lowercase())
        }
    }.distinct()

    fun videoCodecs(request: PlaybackRequest): List<String> = request.videoCodecs.flatMap { c ->
        when (c.lowercase()) {
            "h265" -> listOf("hevc")
            "mpeg2" -> listOf("mpeg2video")
            else -> listOf(c.lowercase())
        }
    }.distinct()

    fun audioCodecs(request: PlaybackRequest): List<String> = (request.audioCodecs + request.audioPassthrough).flatMap { c ->
        when (c.lowercase()) {
            "dca", "dts" -> listOf("dts", "dca")
            "mp3" -> listOf("mp3")
            else -> listOf(c.lowercase())
        }
    }.distinct()

    /** Video range types the device shows as they are; others are tone-mapped by the server. Jellyfin names. */
    fun videoRanges(request: PlaybackRequest): List<String> = buildList {
        add("SDR")
        add("DOVIWithSDR")
        if (request.supportsHdr) addAll(listOf("HDR10", "HDR10Plus", "HLG", "DOVIWithHDR10", "DOVIWithHLG", "DOVIWithHDR10Plus", "DOVIWithEL", "DOVIWithELHDR10Plus"))
        if (request.supportsDolbyVision) addAll(listOf("DOVI", "DOVIInvalid"))
    }

    /**
     * Emby can't be told which HDR formats the TV shows, so for an HDR file on a TV without HDR only H.264 is offered:
     * the server then re-encodes (and tone-maps) instead of sending the HDR picture as it is.
     */
    fun embySdrOnly(flavour: JfFlavour, request: PlaybackRequest, source: JfMediaSource?): Boolean {
        if (flavour != JfFlavour.EMBY || request.supportsHdr) return false
        val video = source?.video() ?: return false
        return tv.halko.app.core.model.hdrBadge(JellyfinMapper.hdrRaw(video)) != null
    }

    /**
     * The stream index of a same-language audio track the output takes as it is, when the default track is in a format
     * it can't ([PlaybackRequest.audioAvoided]); null leaves the choice to the server, which then converts the sound.
     */
    fun audioStreamIndex(source: JfMediaSource?, request: PlaybackRequest): Int? {
        if (source == null || request.audioAvoided.isEmpty()) return null
        val audio = source.streams.filter { it.type == "Audio" && !it.external }
        if (audio.isEmpty()) return null
        val chosen = audio.indexOfFirst { it.isDefault }.takeIf { it >= 0 } ?: 0
        val alternative = request.passthroughAlternative(audio.map { AudioStreamInfo(it.codec, it.language) }, chosen)
        return alternative?.let { audio[it].index }
    }

    fun deviceProfile(request: PlaybackRequest, flavour: JfFlavour, sdrOnly: Boolean = false): JsonObject {
        val maxBps = request.maxBitrateKbps?.let { it * 1000 } ?: DEFAULT_MAX_BPS
        val audio = audioCodecs(request).joinToString(",")
        val video = if (sdrOnly) listOf("h264") else videoCodecs(request)
        return buildJsonObject {
            put("Name", "Halko")
            put("MaxStreamingBitrate", maxBps)
            put("MaxStaticBitrate", maxBps)
            put("MusicStreamingTranscodingBitrate", 384_000)
            putJsonArray("DirectPlayProfiles") {
                addJsonObject {
                    put("Type", "Video")
                    put("Container", containers(request).joinToString(","))
                    put("VideoCodec", video.joinToString(","))
                    put("AudioCodec", audio)
                }
                addJsonObject {
                    put("Type", "Audio")
                    put("Container", "mp3,aac,m4a,flac,ogg,opus,wav")
                }
            }
            putJsonArray("TranscodingProfiles") {
                addJsonObject {
                    put("Type", "Video")
                    put("Container", "ts")
                    put("Protocol", "hls")
                    put("Context", "Streaming")
                    // A conversion for a device that decodes HEVC only at 8 bits could come back as 10-bit HEVC: H.264 only.
                    val targets = video.filter { it == "h264" || (it == "hevc" && "hevc" !in request.eightBitOnly) }
                    put("VideoCodec", targets.ifEmpty { listOf("h264") }.joinToString(","))
                    put("AudioCodec", listOf("aac", "ac3", "eac3").filter { it == "aac" || it in audio.split(',') }.joinToString(","))
                    put("MaxAudioChannels", "6")
                    put("MinSegments", 1)
                    put("BreakOnNonKeyFrames", true)
                    put("CopyTimestamps", false)
                }
                addJsonObject {
                    put("Type", "Audio")
                    put("Container", "mp3")
                    put("Protocol", "http")
                    put("Context", "Streaming")
                    put("AudioCodec", "mp3")
                }
            }
            putJsonArray("ContainerProfiles") {}
            putJsonArray("CodecProfiles") {
                // A picture height limit: a taller file is converted instead of played as it is.
                request.maxHeight?.let { height ->
                    addJsonObject {
                        put("Type", "Video")
                        putJsonArray("Conditions") {
                            addJsonObject {
                                put("Condition", "LessThanEqual")
                                put("Property", "Height")
                                put("Value", height.toString())
                                put("IsRequired", true)
                            }
                        }
                    }
                }
                // Emby doesn't know VideoRangeType; it decides HDR from the device's own settings.
                val ranged = if (flavour == JfFlavour.JELLYFIN) listOf("hevc", "av1") else emptyList()
                val eightBit = videoCodecs(request.copy(videoCodecs = request.eightBitOnly))
                for (codec in (ranged + eightBit).distinct()) {
                    addJsonObject {
                        put("Type", "Video")
                        put("Codec", codec)
                        putJsonArray("Conditions") {
                            if (codec in ranged) {
                                addJsonObject {
                                    put("Condition", "EqualsAny")
                                    put("Property", "VideoRangeType")
                                    put("Value", videoRanges(request).joinToString("|"))
                                    put("IsRequired", false)
                                }
                            }
                            // This device decodes the codec only at 8 bits: a 10-bit file is converted, never copied.
                            if (codec in eightBit) {
                                addJsonObject {
                                    put("Condition", "LessThanEqual")
                                    put("Property", "VideoBitDepth")
                                    put("Value", "8")
                                    put("IsRequired", true)
                                }
                            }
                        }
                    }
                }
            }
            putJsonArray("SubtitleProfiles") {
                for (format in listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt")) {
                    addJsonObject { put("Format", format); put("Method", "External") }
                }
                for (format in listOf("srt", "subrip", "ass", "ssa", "vtt", "pgssub", "dvdsub", "dvbsub")) {
                    addJsonObject { put("Format", format); put("Method", "Embed") }
                }
            }
        }
    }

    /** The PlaybackInfo body: the profile and what to start, in both servers' field names. */
    fun playbackInfoBody(
        request: PlaybackRequest,
        flavour: JfFlavour,
        userId: String,
        startTicks: Long,
        mediaSourceId: String?,
        sdrOnly: Boolean = false,
        audioStreamIndex: Int? = null,
    ): JsonObject = buildJsonObject {
        put("UserId", userId)
        put("StartTimeTicks", startTicks)
        mediaSourceId?.let { put("MediaSourceId", it) }
        audioStreamIndex?.let { put("AudioStreamIndex", it) }
        put("MaxStreamingBitrate", request.maxBitrateKbps?.let { it * 1000 } ?: DEFAULT_MAX_BPS)
        put("AutoOpenLiveStream", true)
        // Re-encoding the picture alone rules out playing or remuxing the file as it is, but the sound can still be copied.
        put("EnableDirectPlay", request.allowDirectPlay && request.copyVideo)
        put("EnableDirectStream", request.allowDirectPlay && request.copyVideo)
        put("EnableTranscoding", request.allowTranscode)
        put("AllowVideoStreamCopy", request.allowDirectPlay && request.copyVideo)
        put("AllowAudioStreamCopy", request.allowDirectPlay)
        put("DeviceProfile", deviceProfile(request, flavour, sdrOnly))
    }

    /** External subtitle files the server delivers alongside the stream; embedded ones the player finds itself. */
    fun subtitles(source: JfMediaSource, resolve: (String) -> String): List<SubtitleTrack> =
        source.streams
            .filter { it.type == "Subtitle" && it.deliveryMethod == "External" && !it.deliveryUrl.isNullOrBlank() }
            .map { s ->
                SubtitleTrack(
                    id = s.index.toString(),
                    language = s.language,
                    label = s.displayTitle ?: s.title ?: s.language ?: "Subtitles",
                    url = resolve(s.deliveryUrl!!),
                    mimeType = subtitleMime(s.deliveryUrl.substringAfterLast('.').substringBefore('?').ifEmpty { s.codec.orEmpty() }),
                )
            }

    fun subtitleMime(format: String?): String? = when (format?.lowercase()) {
        "srt", "subrip" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "vtt", "webvtt" -> "text/vtt"
        else -> null
    }

    /** Jellyfin's media segments (10.10+). Previews and commercials aren't skipped. */
    fun markers(segments: List<JfSegment>): List<PlaybackMarker> = segments.mapNotNull { s ->
        val type = when (s.type) {
            "Intro" -> PlaybackMarker.Type.INTRO
            "Recap" -> PlaybackMarker.Type.RECAP
            "Outro" -> PlaybackMarker.Type.CREDITS
            else -> return@mapNotNull null
        }
        PlaybackMarker(type, s.startTicks / TICKS_PER_MS, s.endTicks / TICKS_PER_MS).takeIf { it.endMs > it.startMs }
    }.sortedBy { it.startMs }

    /** Emby marks intros and credits as chapters (IntroStart, IntroEnd, CreditsStart). */
    fun chapterMarkers(chapters: List<JfChapter>, runtimeMs: Long?): List<PlaybackMarker> {
        val byType = chapters.filter { it.markerType != null }.associateBy { it.markerType }
        val intro = byType["IntroStart"]?.let { start ->
            byType["IntroEnd"]?.let { end -> PlaybackMarker(PlaybackMarker.Type.INTRO, start.startTicks / TICKS_PER_MS, end.startTicks / TICKS_PER_MS) }
        }
        val credits = byType["CreditsStart"]?.let { start ->
            val end = runtimeMs ?: return@let null
            PlaybackMarker(PlaybackMarker.Type.CREDITS, start.startTicks / TICKS_PER_MS, end)
        }
        return listOfNotNull(intro, credits).filter { it.endMs > it.startMs }
    }

    /** Real chapters in order (Emby's marker chapters left out); an untitled one is "Chapter n". */
    fun chapters(chapters: List<JfChapter>, runtimeMs: Long?, image: (index: Int, tag: String) -> String): List<Chapter> {
        val real = chapters.withIndex().filter { it.value.markerType == null || it.value.markerType == "Chapter" }
        if (real.size < 2) return emptyList()
        return real.mapIndexed { n, (index, c) ->
            val start = c.startTicks / TICKS_PER_MS
            val end = real.getOrNull(n + 1)?.value?.startTicks?.div(TICKS_PER_MS) ?: runtimeMs ?: start
            Chapter(
                title = c.name?.takeIf { it.isNotBlank() && !Regex("Chapter \\d+", RegexOption.IGNORE_CASE).matches(it) }
                    ?: c.name?.takeIf { it.isNotBlank() } ?: "Chapter ${n + 1}",
                startMs = start,
                endMs = end,
                thumb = c.imageTag?.let { image(index, it) },
            )
        }
    }

    /** Jellyfin's trickplay sheets for [mediaSourceId] at the width nearest [preferredWidth]. */
    fun trickplay(
        item: JfItem,
        mediaSourceId: String,
        preferredWidth: Int,
        url: (width: Int, index: Int) -> String,
    ): SeekPreviews.Sheets? {
        val widths = item.trickplay[mediaSourceId] ?: item.trickplay.values.firstOrNull() ?: return null
        val info = widths.values.filter { it.width > 0 && it.intervalMs > 0 && it.count > 0 }
            .minByOrNull { kotlin.math.abs(it.width - preferredWidth) } ?: return null
        val perSheet = (info.tileWidth * info.tileHeight).coerceAtLeast(1)
        val sheets = (info.count + perSheet - 1) / perSheet
        return SeekPreviews.Sheets(
            intervalMs = info.intervalMs,
            width = info.width,
            height = info.height,
            columns = info.tileWidth,
            rows = info.tileHeight,
            count = info.count,
            urls = (0 until sheets).map { url(info.width, it) },
        )
    }

    fun playMethod(source: JfMediaSource, transcoding: Boolean) = when {
        transcoding -> "Transcode"
        source.supportsDirectPlay -> "DirectPlay"
        else -> "DirectStream"
    }

    fun report(
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String?,
        playMethod: String,
        positionMs: Long,
        paused: Boolean,
    ): JsonObject = buildJsonObject {
        put("ItemId", itemId)
        mediaSourceId?.let { put("MediaSourceId", it) }
        playSessionId?.let { put("PlaySessionId", it) }
        put("PlayMethod", playMethod)
        put("PositionTicks", positionMs * TICKS_PER_MS)
        put("IsPaused", paused)
        put("CanSeek", true)
    }
}

/** Tells the server what's playing, so resume points, "Now playing" and watched marks stay current. */
internal class JellyfinPlaybackSession(
    override val url: String,
    override val headers: Map<String, String>,
    override val isTranscode: Boolean,
    override val subtitles: List<SubtitleTrack>,
    override val startPositionMs: Long,
    override val durationMs: Long?,
    override val markers: List<PlaybackMarker>,
    override val chapters: List<Chapter>,
    private val previews: SeekPreviews?,
    private val itemId: String,
    private val mediaSourceId: String?,
    private val playSessionId: String?,
    private val playMethod: String,
    private val http: JellyfinHttp,
    override val subtitlePreference: SubtitlePreference? = null,
) : PlaybackSession {

    @Volatile private var started = false

    /** One report at a time: two sent together could both be a start. */
    private val reporting = Mutex()

    override suspend fun seekPreviews(): SeekPreviews? = previews

    override suspend fun reportProgress(positionMs: Long, durationMs: Long, state: PlayerState) {
        val body = JellyfinPlayback.report(itemId, mediaSourceId, playSessionId, playMethod, positionMs, state == PlayerState.PAUSED)
        reporting.withLock {
            if (!started) {
                // Marked started only once the server has it: a refused start is sent again as a start.
                http.post("Sessions/Playing", json = body.toString())
                started = true
            } else {
                http.post("Sessions/Playing/Progress", json = body.toString())
            }
        }
    }

    override suspend fun stop(positionMs: Long, durationMs: Long) {
        val body = JellyfinPlayback.report(itemId, mediaSourceId, playSessionId, playMethod, positionMs, false)
        try {
            http.post("Sessions/Playing/Stopped", json = body.toString())
        } finally {
            // The conversion is ended even when the stop report fails, or it runs on until the server notices.
            if (isTranscode && playSessionId != null) {
                // Even when the stop itself was cancelled.
                withContext(NonCancellable) {
                    runCatchingCancellable { http.delete("Videos/ActiveEncodings", mapOf("DeviceId" to http.deviceId, "PlaySessionId" to playSessionId)) }
                }
            }
        }
    }
}
