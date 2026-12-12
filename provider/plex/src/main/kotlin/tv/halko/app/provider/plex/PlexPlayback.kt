// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import okhttp3.HttpUrl
import tv.halko.app.provider.AudioStreamInfo
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.SubtitleTrack
import tv.halko.app.provider.passthroughAlternative

/**
 * Direct play vs transcode decision and URL building. Codec and container names
 * follow Plex/ffmpeg naming (h264, hevc, av1, aac, ac3, eac3, dca, truehd, mkv, mp4…).
 */
internal object PlexPlayback {

    fun canDirectPlay(media: PlexMedia, request: PlaybackRequest): Boolean {
        val container = media.container?.lowercase() ?: return false
        val video = media.videoCodec?.lowercase()
        val audio = media.audioCodec?.lowercase()
        val containerOk = container.split(',').any { it in request.containers }
        val videoOk = video == null || video in request.videoCodecs
        val audioOk = audio == null || audio in request.audioCodecs || audio in request.audioPassthrough ||
            playsAlternativeAudio(media, request)
        val maxKbps = request.maxBitrateKbps
        val bitrate = media.bitrate
        val bitrateOk = maxKbps == null || bitrate == null || bitrate <= maxKbps
        return request.allowDirectPlay && request.copyVideo && containerOk && videoOk && audioOk && bitrateOk && fitsHeight(media, request.maxHeight) &&
            screenShows(media, request) && decodes(media, request)
    }

    /**
     * True when the default audio is in a format the output can't take ([PlaybackRequest.audioAvoided]) but the file
     * has a same-language track it takes as it is: the player switches to that track, so the file can still be played.
     */
    fun playsAlternativeAudio(media: PlexMedia, request: PlaybackRequest): Boolean {
        if (request.audioAvoided.isEmpty()) return false
        val audio = media.parts.firstOrNull()?.streams.orEmpty().filter { it.streamType == 2 }
        val chosen = audio.indexOfFirst { it.selected }.takeIf { it >= 0 }
            ?: audio.indexOfFirst { it.codec.equals(media.audioCodec, ignoreCase = true) }.takeIf { it >= 0 }
            ?: return false
        return request.passthroughAlternative(audio.map { AudioStreamInfo(it.codec, it.languageCode) }, chosen) != null
    }

    /** False when the picture is 10-bit in a codec this device decodes only at 8 bits: it must be converted, not copied. */
    fun decodes(media: PlexMedia, request: PlaybackRequest): Boolean {
        val codec = media.videoCodec?.lowercase() ?: return true
        if (codec !in request.eightBitOnly) return true
        val video = media.parts.flatMap { it.streams }.firstOrNull { it.streamType == 1 } ?: return true
        return (video.bitDepth ?: 8) <= 8
    }

    /**
     * False when the file's picture is HDR or Dolby Vision that this screen can't show: played as it is, it would look
     * washed out (HDR on an SDR screen) or green and purple (Dolby Vision with no other layer). Such a file is converted.
     */
    fun screenShows(media: PlexMedia, request: PlaybackRequest): Boolean {
        val video = media.parts.flatMap { it.streams }.firstOrNull { it.streamType == 1 } ?: return true
        if (video.dolbyVision && !request.supportsDolbyVision) {
            // Without Dolby Vision the player shows the base layer, if the file has one this screen can show.
            return when (video.doviBaseLayer) {
                DOVI_BASE_SDR -> true
                DOVI_BASE_HDR10, DOVI_BASE_HLG, DOVI_BASE_DISC_HDR10 -> request.supportsHdr
                else -> false
            }
        }
        return request.supportsHdr || video.dolbyVision || video.colorTrc?.lowercase() !in HDR_TRANSFERS
    }

    /** The picture's height in lines, judged by its width too so a wide cinema crop counts as its class. */
    fun pictureLines(width: Int?, height: Int?): Int? {
        if (width == null && height == null) return null
        return maxOf(height ?: 0, (width ?: 0) * 9 / 16)
    }

    /** False when the file's picture is taller than [maxHeight]; true when it fits or isn't known. */
    fun fitsHeight(media: PlexMedia, maxHeight: Int?): Boolean {
        val lines = pictureLines(media.width, media.height) ?: return true
        return maxHeight == null || lines <= maxHeight
    }

    /** Plex's `videoResolution` for a height limit (16:9 sizes). */
    fun resolutionFor(maxHeight: Int): String = when {
        maxHeight >= 2160 -> "3840x2160"
        maxHeight >= 1080 -> "1920x1080"
        maxHeight >= 720 -> "1280x720"
        else -> "854x480"
    }

    /** HLS from Plex's universal transcoder; it direct-streams whatever it can and transcodes the rest. */
    fun transcodeUrl(
        base: HttpUrl,
        ratingKey: String,
        startMs: Long,
        sessionId: String,
        request: PlaybackRequest,
        clientId: String,
        token: String,
        mediaIndex: Int = 0,
        media: PlexMedia? = null,
    ): HttpUrl = base.newBuilder()
        .encodedPath("/video/:/transcode/universal/start.m3u8")
        .addQueryParameter("path", "/library/metadata/$ratingKey")
        .addQueryParameter("mediaIndex", mediaIndex.toString())
        .addQueryParameter("partIndex", "0")
        .addQueryParameter("protocol", "hls")
        .addQueryParameter("fastSeek", "1")
        .addQueryParameter("directPlay", "0")
        // Copying a picture the screen can't show, or the device can't decode, would keep it wrong: the server
        // re-encodes (and tone-maps) it instead.
        .addQueryParameter("directStream", if (request.allowDirectPlay && request.copyVideo && (media == null || (screenShows(media, request) && decodes(media, request)))) "1" else "0")
        .addQueryParameter("directStreamAudio", if (request.allowDirectPlay) "1" else "0")
        .addQueryParameter("videoQuality", "100")
        .addQueryParameter("maxVideoBitrate", (request.maxBitrateKbps ?: DEFAULT_MAX_KBPS).toString())
        .apply { request.maxHeight?.let { addQueryParameter("videoResolution", resolutionFor(it)) } }
        .addQueryParameter("subtitles", "auto")
        .addQueryParameter("offset", (startMs / 1000).toString())
        .addQueryParameter("session", sessionId)
        .addQueryParameter("X-Plex-Session-Identifier", sessionId)
        .addQueryParameter("X-Plex-Client-Identifier", clientId)
        .addQueryParameter("X-Plex-Product", PLEX_PRODUCT)
        .addQueryParameter("X-Plex-Platform", "Android")
        .addQueryParameter("X-Plex-Token", token)
        .build()

    /**
     * [path] as the server names it, resolved against [base], with the token only when it is at the server itself (its
     * scheme, host and port): an address the server gives on another host never gets the token. Null when unusable.
     */
    fun signed(base: HttpUrl, path: String, token: String): HttpUrl? {
        if (path.isBlank()) return null
        val url = base.resolve(path) ?: return null
        val atServer = url.scheme == base.scheme && url.host == base.host && url.port == base.port
        return if (atServer) url.newBuilder().addQueryParameter("X-Plex-Token", token).build() else url
    }

    /** External subtitle files; embedded tracks are exposed by the player itself. */
    fun sidecarSubtitles(part: PlexPart, base: HttpUrl, token: String): List<SubtitleTrack> =
        part.streams
            .filter { it.streamType == 3 }
            .mapNotNull { s ->
                val url = s.key?.let { signed(base, it, token) } ?: return@mapNotNull null
                SubtitleTrack(
                    id = s.id.toString(),
                    language = s.languageCode,
                    label = s.displayTitle ?: s.languageCode ?: "Subtitles",
                    url = url.toString(),
                    mimeType = subtitleMime(s.codec),
                )
            }

    fun subtitleMime(codec: String?): String? = when (codec?.lowercase()) {
        "srt", "subrip" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "vtt", "webvtt" -> "text/vtt"
        "pgs" -> "application/pgs"
        else -> null
    }

    fun markers(m: PlexMetadata): List<PlaybackMarker> = m.markers.mapNotNull { marker ->
        val type = when (marker.type) {
            "intro" -> PlaybackMarker.Type.INTRO
            "credits" -> PlaybackMarker.Type.CREDITS
            else -> return@mapNotNull null
        }
        PlaybackMarker(type, marker.startTimeOffset, marker.endTimeOffset).takeIf { it.endMs > it.startMs }
    }

    /** Chapters in order; an untitled one is "Chapter n". */
    fun chapters(m: PlexMetadata, image: (String?) -> String?): List<tv.halko.app.provider.Chapter> =
        m.chapters.sortedBy { it.startTimeOffset }.mapIndexed { i, c ->
            tv.halko.app.provider.Chapter(
                title = c.tag?.takeIf { it.isNotBlank() } ?: "Chapter ${i + 1}",
                startMs = c.startTimeOffset,
                endMs = c.endTimeOffset,
                thumb = image(c.thumb),
            )
        }

    /** The part's BIF preview index, when Plex has generated one ("Generate video preview thumbnails"). */
    fun previews(part: PlexPart, base: HttpUrl, token: String): tv.halko.app.provider.SeekPreviews? {
        val id = part.id ?: return null
        if (part.indexes?.split(',')?.contains("sd") != true) return null
        val url = base.newBuilder()
            .encodedPath("/library/parts/$id/indexes/sd")
            .addQueryParameter("interval", "10000")
            .addQueryParameter("X-Plex-Token", token)
            .build()
        return tv.halko.app.provider.SeekPreviews.Bif(url.toString())
    }

    private const val DEFAULT_MAX_KBPS = 40_000

    /** Transfer functions of HDR pictures: PQ (HDR10, HDR10+) and HLG. */
    private val HDR_TRANSFERS = setOf("smpte2084", "arib-std-b67")

    /** Dolby Vision base-layer compatibility ids (DOVIBLCompatID). */
    private const val DOVI_BASE_HDR10 = 1
    private const val DOVI_BASE_SDR = 2
    private const val DOVI_BASE_HLG = 4
    private const val DOVI_BASE_DISC_HDR10 = 6
}

/** Reports playback state to the server's timeline so resume points and "Now Playing" stay current. */
internal class PlexPlaybackSession(
    override val url: String,
    override val isTranscode: Boolean,
    override val subtitles: List<SubtitleTrack>,
    override val startPositionMs: Long,
    private val ratingKey: String,
    private val sessionId: String,
    private val report: suspend (path: String, params: Map<String, String>) -> Unit,
    override val markers: List<PlaybackMarker> = emptyList(),
    override val chapters: List<tv.halko.app.provider.Chapter> = emptyList(),
    private val previews: tv.halko.app.provider.SeekPreviews? = null,
) : PlaybackSession {

    override suspend fun seekPreviews(): tv.halko.app.provider.SeekPreviews? = previews

    // Token travels in the URL; no extra headers needed.
    override val headers: Map<String, String> = emptyMap()

    override suspend fun reportProgress(positionMs: Long, durationMs: Long, state: PlayerState) {
        timeline(positionMs, durationMs, state)
    }

    /** The conversion is ended even when the last report fails, or the server would carry on converting. */
    override suspend fun stop(positionMs: Long, durationMs: Long) {
        val reported = runCatching { timeline(positionMs, durationMs, PlayerState.STOPPED) }
        val stopped = if (isTranscode) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { report("/video/:/transcode/universal/stop", mapOf("session" to sessionId)) }
            }
        } else {
            Result.success(Unit)
        }
        // The report's failure (an expired sign-in, say) is the one the caller hears; the stop's is kept with it.
        reported.exceptionOrNull()?.let { e -> stopped.exceptionOrNull()?.let(e::addSuppressed); throw e }
        stopped.getOrThrow()
    }

    private suspend fun timeline(positionMs: Long, durationMs: Long, state: PlayerState) {
        report(
            "/:/timeline",
            mapOf(
                "ratingKey" to ratingKey,
                "key" to "/library/metadata/$ratingKey",
                "state" to when (state) {
                    PlayerState.PLAYING -> "playing"
                    PlayerState.PAUSED -> "paused"
                    PlayerState.BUFFERING -> "buffering"
                    PlayerState.STOPPED -> "stopped"
                },
                "time" to positionMs.toString(),
                "duration" to durationMs.toString(),
                "X-Plex-Session-Identifier" to sessionId,
            ),
        )
    }
}
