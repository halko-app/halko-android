// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.provider.AiSubtitleKind
import tv.halko.app.provider.HdrFormats
import tv.halko.app.provider.HdrSupport
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.PlayerState
import tv.halko.app.provider.QualityOption
import tv.halko.app.provider.Replan
import tv.halko.app.provider.SubtitlePreference
import tv.halko.app.provider.SubtitleResult
import tv.halko.app.provider.SubtitleTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/*
 * Silo playback protocol v3 (docs/architecture/playback-protocol-v3.md in silo-server):
 * GET /playback/capabilities for the installation id, POST /playback/start with the
 * device's capabilities to receive a plan, sequenced POST /playback/{id}/progress, and
 * DELETE /playback/{id} with a client-minted stop id.
 */

internal const val PROTOCOL_V3 = 3
private const val FEATURE_PLAN_V3 = "playback_plan_v3"
/** Halko can leave a session the server ended for being paused too long (§6.3). */
private const val FEATURE_PAUSED_TIMEOUT = "paused_timeout_v1"
private val CLIENT_FEATURES = listOf(FEATURE_PLAN_V3, FEATURE_PAUSED_TIMEOUT)
private const val PROGRESSIVE_REMUX = "server_remux_progressive"
internal const val HLS_CONTAINER = "hls"

@Serializable
internal data class PlaybackCapabilities(
    val installationId: String? = null,
    val protocolVersions: List<Int> = emptyList(),
    val state: String = "",
    val allowed: Boolean = false,
)

@Serializable
internal data class StartBody(
    val installationId: String,
    val protocolVersion: Int = PROTOCOL_V3,
    val clientFeatures: List<String> = CLIENT_FEATURES,
    val fileId: String,
    val profileId: String,
    val playbackAttemptId: String,
    val qualityPreference: String = "auto",
    val subtitleFidelityPreference: String = "compatible",
    val clientCapabilities: CodecCapabilities,
    val clientPlaybackContext: PlaybackContext,
    val startPosition: Double? = null,
    val bandwidthCapKbps: Int? = null,
)

@Serializable
internal data class CodecCapabilities(
    /** Read from Android's MediaCodecList, i.e. reported by the platform. */
    val videoEvidence: String = "platform_attested",
    val audioEvidence: String = "platform_attested",
    val codecsVideo: List<String>,
    val codecsVideoHardware: List<String>,
    val codecsAudio: List<String>,
    val containers: List<String>,
    val hdr: Boolean,
    /** What the decoders handle, whatever the display; null when the display couldn't be asked. */
    val hdrDetails: HdrDetails? = null,
)

/** Silo's HDR record: the ranges and Dolby Vision profiles supported (with a level bound for each when known). */
@Serializable
internal data class HdrDetails(
    val hdr10: Boolean = false,
    val hdr10Plus: Boolean = false,
    val hlg: Boolean = false,
    val dolbyVisionProfiles: List<Int> = emptyList(),
    val dolbyVisionProfileLevels: List<DolbyVisionLevel>? = null,
)

@Serializable
internal data class DolbyVisionLevel(val profile: Int, val maxLevel: Int)

/**
 * The display's own HDR facts and how they were found: "exact" when the platform answered (no types then means an
 * SDR display) or "unknown", which tells the server not to plan any HDR output.
 */
@Serializable
internal data class OutputDisplay(val hdrEvidence: String, val hdrTypes: HdrDetails? = null)

@Serializable
internal data class PlaybackContext(
    val protocolVersion: Int = PROTOCOL_V3,
    val formFactor: String,
    val appVersion: String,
    val device: DeviceContext,
    val output: OutputContext = OutputContext(),
    val deliveries: Map<String, DeliveryCapability>,
)

@Serializable
internal data class DeviceContext(val platform: String = "android")

@Serializable
internal data class OutputContext(
    val outputContextId: String = "default",
    /** What can be shown as it is: decoders and display together. The server plans native HDR only from this. */
    val hdrDetails: HdrDetails? = null,
    val display: OutputDisplay? = null,
)

@Serializable
internal data class DeliveryCapability(
    val enabled: Boolean = true,
    val supportedOnDevice: Boolean = true,
    val containers: List<String>,
    val videoCodecs: List<String>,
    val audioDecodeCodecs: List<String>,
    val audioPassthroughCodecs: List<String>,
    val subtitles: SubtitleCapabilities = SubtitleCapabilities(),
    val features: List<String> = emptyList(),
    val authHeaderRefresh: Boolean = false,
    val validatedClaims: List<String> = emptyList(),
    val transformations: List<JsonObject> = emptyList(),
)

/**
 * What the player renders: embedded and sidecar text subtitles plus embedded PGS/DVB bitmaps, and ASS / SSA as
 * authored when [PlaybackRequest.assStyling] says so.
 */
@Serializable
internal data class SubtitleCapabilities(
    val embeddedText: Boolean = true,
    val sidecarText: Boolean = true,
    val assStyling: Boolean = false,
    val embeddedBitmap: Boolean = true,
    val sidecarBitmap: Boolean = false,
    val fontAttachments: Boolean = false,
)

@Serializable
internal data class Decision(
    val outcome: String,
    val sessionId: String? = null,
    val playbackPlan: Plan? = null,
    val terminal: Terminal? = null,
)

@Serializable
internal data class Plan(
    val sessionId: String? = null,
    val planId: String = "",
    val planAttemptKey: String = "",
    val delivery: String = "",
    val stream: Stream,
    val timeline: Timeline = Timeline(),
    val subtitle: SubtitleDecision? = null,
    val availableQualities: List<AvailableQuality> = emptyList(),
    val source: SourceDescriptor? = null,
)

@Serializable
internal data class SubtitleDecision(val mode: String = "off", val trackId: String? = null, val inventory: List<SubtitleItem> = emptyList())

/** One subtitle the title has; `sidecar` ones can be fetched from [url] (source timeline). */
@Serializable
internal data class SubtitleItem(
    val trackId: String,
    val combinedIndex: Int? = null,
    val source: String = "",
    val codec: String? = null,
    val language: String? = null,
    val label: String? = null,
    val forced: Boolean = false,
    val hearingImpaired: Boolean = false,
    val delivery: String = "",
    val unplayable: Boolean = false,
    val url: String? = null,
    /** Downloaded, uploaded and generated subtitles: the stored subtitle's id. */
    val storedSubtitleId: Long? = null,
)

@Serializable
internal data class AvailableQuality(
    val label: String,
    val displayName: String? = null,
    val height: Int? = null,
    val bitrateKbps: Int? = null,
    val preservesSource: Boolean = false,
)

@Serializable
internal data class SourceDescriptor(val durationSeconds: Double? = null)

@Serializable
internal data class Stream(
    val url: String,
    val protocol: String = "",
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
internal data class Timeline(
    val playerStartSeconds: Double = 0.0,
    val timelineOffsetSeconds: Double = 0.0,
    val canSeekAnywhere: Boolean = true,
)

/** POST /playback/{session_id}/replan: a new plan for the same session (§6 of the protocol). */
@Serializable
internal data class ReplanBody(
    val protocolVersion: Int = PROTOCOL_V3,
    val clientFeatures: List<String> = CLIENT_FEATURES,
    val operation: String,
    val installationId: String,
    val playbackAttemptId: String,
    val replanRequestId: String,
    val failedPlanId: String,
    val planAttemptId: String,
    val planAttemptKey: String,
    val attemptedPlanKeys: List<String>,
    val attemptCount: Int,
    val positionSeconds: Double,
    val qualityPreference: String? = null,
    val failure: FailureBody? = null,
    val bandwidthCapKbps: Int? = null,
    val clientCapabilities: CodecCapabilities,
    val clientPlaybackContext: PlaybackContext,
    /**
     * Required on every replan: a request without it is refused. Empty keeps the tracks playing now, except on a
     * track_change, where an omitted subtitle means subtitles off.
     */
    val selectedTracks: SelectedTracks = SelectedTracks(),
)

/** A track_change's wanted tracks; an omitted subtitle there means subtitles off. */
@Serializable
internal data class SelectedTracks(val subtitle: TrackIdentity? = null)

@Serializable
internal data class TrackIdentity(val id: String, val index: Int? = null)

@Serializable
internal data class FailureBody(val classification: String, val message: String? = null)

@Serializable
internal data class Terminal(val reason: String = "", val message: String = "", val retryable: Boolean = false)

@Serializable
internal data class ProgressBody(
    val installationId: String,
    val sequence: Long,
    val position: Double,
    val isPaused: Boolean,
)

@Serializable
internal data class StopBody(
    val installationId: String,
    val stopId: String,
    val position: Double,
    val sequence: Long,
    val isPaused: Boolean = true,
)

internal object SiloPlaybackRequests {

    /**
     * The output's HDR facts. An unknown display is reported as such, with an empty output record so a server that
     * predates the display record doesn't fall back to the decoders' facts and claim HDR the display may not show.
     */
    fun output(hdr: HdrSupport?): OutputContext =
        if (hdr == null) {
            OutputContext(hdrDetails = HdrDetails(), display = OutputDisplay(hdrEvidence = "unknown"))
        } else {
            OutputContext(
                hdrDetails = hdrDetails(hdr.output),
                display = OutputDisplay(hdrEvidence = "exact", hdrTypes = hdrDetails(hdr.display)),
            )
        }

    /** Levels go only when every profile has one: once any is bounded, the server refuses a profile without one. */
    fun hdrDetails(formats: HdrFormats): HdrDetails {
        val profiles = formats.dolbyVision.keys.filter { it >= 0 }.sorted().take(16)
        val levels = profiles.map { DolbyVisionLevel(it, formats.dolbyVision.getValue(it)) }
            .takeIf { list -> list.isNotEmpty() && list.all { it.maxLevel in 1..13 } }
        return HdrDetails(
            hdr10 = formats.hdr10,
            hdr10Plus = formats.hdr10Plus,
            hlg = formats.hlg,
            dolbyVisionProfiles = profiles,
            dolbyVisionProfileLevels = levels,
        )
    }

    /** Plex/ffmpeg names from [PlaybackRequest] to the names Silo normalises to. */
    private fun audioNames(codecs: Set<String>): List<String> =
        codecs.flatMap { if (it == "dca") listOf("dca", "dts") else listOf(it) }.distinct()

    fun startBody(
        installationId: String,
        fileId: String,
        profileId: String,
        request: PlaybackRequest,
        startSeconds: Double?,
        host: HostContext,
    ): StartBody {
        val video = request.videoCodecs.toList()
        val audio = audioNames(request.audioCodecs)
        val passthrough = audioNames(request.audioPassthrough)
        // Silo names MKV "matroska" or "mkv" depending on how the file was probed.
        val containers = request.containers.toList().let { if ("mkv" in it && "matroska" !in it) it + "matroska" else it }
        // Media3 plays files directly, progressive remuxes and HLS from the server alike.
        val delivery = DeliveryCapability(
            containers = containers,
            videoCodecs = video,
            audioDecodeCodecs = audio,
            audioPassthroughCodecs = passthrough,
            subtitles = SubtitleCapabilities(assStyling = request.assStyling),
        )
        // A file read as it is brings its attached fonts with its subtitle tracks; a server stream doesn't.
        val original = delivery.copy(subtitles = delivery.subtitles.copy(fontAttachments = request.assStyling))
        // Silo labels every HLS plan's container "hls" and refuses the delivery unless it's listed;
        // the segments themselves (MPEG-TS or fMP4) are Media3's business.
        val hls = delivery.copy(containers = listOf(HLS_CONTAINER))
        return StartBody(
            installationId = installationId,
            fileId = fileId,
            profileId = profileId,
            playbackAttemptId = UUID.randomUUID().toString(),
            clientCapabilities = CodecCapabilities(
                codecsVideo = video,
                codecsVideoHardware = video,
                codecsAudio = audio,
                containers = containers,
                hdr = request.supportsHdr,
                hdrDetails = request.hdr?.decoders?.let(::hdrDetails),
            ),
            clientPlaybackContext = PlaybackContext(
                formFactor = if (host.isTelevision) "tv" else "phone",
                appVersion = host.appVersion,
                device = DeviceContext(),
                output = output(request.hdr),
                deliveries = buildMap {
                    // An empty container list means "let the server transcode" (Halko's fallback).
                    if (containers.isNotEmpty() && request.allowDirectPlay && request.copyVideo) {
                        put("original_http", original)
                        put("progressive", delivery)
                    }
                    put("hls", hls)
                },
            ),
            startPosition = startSeconds,
            bandwidthCapKbps = request.maxBitrateKbps,
            qualityPreference = request.maxHeight?.let { "${it}p" } ?: "auto",
        )
    }
}

internal fun SiloPlaybackRequests.previews(
    t: SiloTrickplay,
    absolute: (String) -> String,
    offsetMs: Long,
): tv.halko.app.provider.SeekPreviews.Sheets? {
    if (t.intervalMs <= 0 || t.tileColumns <= 0 || t.tileRows <= 0 || t.thumbnailCount <= 0 || t.sheets.isEmpty()) return null
    return tv.halko.app.provider.SeekPreviews.Sheets(
        intervalMs = t.intervalMs,
        width = t.thumbnailWidth,
        height = t.thumbnailHeight,
        columns = t.tileColumns,
        rows = t.tileRows,
        count = t.thumbnailCount,
        urls = t.sheets.sortedBy { it.index }.map { absolute(it.url) },
        timelineOffsetMs = offsetMs,
    )
}

/**
 * What a Silo playback attempt keeps across replans: the start request (its id, capabilities and context are echoed
 * on every replan), the plans tried so far, and the progress sequence, which runs on through every plan.
 */
internal class SiloAttempt(
    val http: SiloHttp,
    val start: StartBody,
    val sessionId: String,
    val contentId: String,
    /** Intro / recap / credits in source seconds. */
    val markers: List<PlaybackMarker>,
    /** The played file's chapters on the source timeline. */
    val chapters: List<tv.halko.app.provider.Chapter> = emptyList(),
    val subtitlePreference: SubtitlePreference? = null,
) {
    val sequence = AtomicLong(0)
    val attemptedKeys = ArrayList<String>()
    var failures = 0

    /** The quality asked for, sent with every replan (Silo requires it; a missing one would mean automatic). */
    @Volatile var quality: String = start.qualityPreference

    /** The playback's control lane, shared by every plan of this attempt. */
    val control by lazy { SiloControl(http, sessionId, start.installationId.ifBlank { null }) }
}

/** Builds the player's view of one plan. */
internal fun SiloAttempt.session(plan: Plan): SiloPlaybackSession {
    if (plan.planAttemptKey.isNotEmpty() && plan.planAttemptKey !in attemptedKeys) attemptedKeys += plan.planAttemptKey
    return SiloPlaybackSession(this, plan)
}

/** The profile's subtitle wishes as the title's detail resolves them; null when it sends none. */
internal fun SiloPlaybackRequests.subtitlePreference(detail: CatalogItem): SubtitlePreference? {
    val mode = detail.effectiveSubtitleMode
    val language = detail.effectiveSubtitleLanguage
    val last = detail.effectiveSubtitleTrackSignature
    if (mode == null && language == null && detail.effectiveShowForcedSubtitles == null && last == null) return null
    return SubtitlePreference(
        // Silo's players treat any other mode (unset, "default") as automatic.
        mode = when (mode) {
            "off" -> SubtitlePreference.Mode.OFF
            "always" -> SubtitlePreference.Mode.ALWAYS
            else -> SubtitlePreference.Mode.AUTO
        },
        language = language,
        showForced = detail.effectiveShowForcedSubtitles ?: true,
        lastTrack = last?.let { SubtitlePreference.Track(it.language, it.forced, it.hearingImpaired, it.label) },
    )
}

/**
 * Sidecar subtitles Media3 can show, from the plan's inventory. Their cues are on the source timeline. The player sends
 * no account token, so each file carries the stream's signed reference (`st`), which the server accepts for the
 * session's subtitle files as it does for its media.
 */
internal fun SiloPlaybackRequests.sidecars(plan: Plan, absolute: (String) -> String): List<SubtitleTrack> {
    val direct = plan.delivery == "original_http"
    val reference = streamReference(plan.stream.url)
    // The reference authorises this server's files only: a file on another host never receives it.
    val streamOrigin = absolute(plan.stream.url)
    return plan.subtitle?.inventory.orEmpty().mapNotNull { item ->
        val url = item.url?.takeIf { item.delivery == "sidecar" && !item.unplayable } ?: return@mapNotNull null
        // A file played as-is carries its own embedded tracks; a server stream doesn't, so offer those as files too.
        if (direct && item.source == "embedded") return@mapNotNull null
        val mime = sidecarMime(url) ?: return@mapNotNull null
        val language = item.language?.takeIf { it.isNotBlank() && it != "und" }
        val label = listOfNotNull(
            item.label?.takeIf { it.isNotBlank() } ?: language ?: "Subtitles",
            "Forced".takeIf { item.forced },
            "SDH".takeIf { item.hearingImpaired },
        ).joinToString(" · ")
        SubtitleTrack(id = item.trackId, language = language, label = label, url = absolute(if (sameOrigin(absolute(url), streamOrigin)) withStreamReference(url, reference) else url), mimeType = mime)
    }
}

/** The signed stream reference a plan's stream URL carries (still URL-encoded), or null when it has none. */
internal fun streamReference(url: String): String? =
    url.substringAfter('?', "").substringBefore('#').split('&')
        .firstOrNull { it.startsWith("$STREAM_REFERENCE=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

/** [url] with the stream reference added, unless it has one already or there is none. */
internal fun withStreamReference(url: String, reference: String?): String {
    if (reference == null || streamReference(url) != null) return url
    val (path, fragment) = url.substringBefore('#') to url.substringAfter('#', "")
    val joined = path + (if ('?' in path) "&" else "?") + "$STREAM_REFERENCE=$reference"
    return if (fragment.isEmpty()) joined else "$joined#$fragment"
}

private const val STREAM_REFERENCE = "st"

/** True when [a] and [b] are absolute addresses with the same scheme, host and port; false when either can't be read. */
internal fun sameOrigin(a: String, b: String): Boolean {
    fun origin(url: String): Triple<String, String, Int>? = runCatching {
        val uri = java.net.URI(url)
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else if (scheme == "http") 80 else return null
        Triple(scheme, host, port)
    }.getOrNull()
    val left = origin(a) ?: return false
    return left == origin(b)
}

/** The format a sidecar URL serves, from its extension; null for formats the player can't load as a file. */
internal fun sidecarMime(url: String): String? = when (url.substringBefore('?').substringAfterLast('.', "").lowercase()) {
    "vtt" -> "text/vtt"
    "srt" -> "application/x-subrip"
    "ass", "ssa" -> "text/x-ssa"
    else -> null
}

/** A Silo plan being played. Positions in and out are on the title's (source) timeline. */
internal class SiloPlaybackSession(
    private val attempt: SiloAttempt,
    internal val plan: Plan,
    /** A fresh id per plan the device runs, echoed when that plan is replaced. */
    private val planAttemptId: String = UUID.randomUUID().toString(),
) : PlaybackSession {
    private val http get() = attempt.http

    override val url: String = http.absolute(plan.stream.url)
    override val headers: Map<String, String> = plan.stream.headers
    override val isTranscode: Boolean = plan.stream.protocol == "hls"
    override val startPositionMs: Long = (plan.timeline.playerStartSeconds * 1000).toLong()
    override val timelineOffsetMs: Long = (plan.timeline.timelineOffsetSeconds * 1000).toLong()
    override val durationMs: Long? = plan.source?.durationSeconds?.takeIf { it > 0 }?.let { (it * 1000).toLong() }
    override val canSeekAnywhere: Boolean = plan.timeline.canSeekAnywhere
    override val markers: List<PlaybackMarker> get() = attempt.markers
    override val subtitlePreference: SubtitlePreference? get() = attempt.subtitlePreference
    override val chapters: List<tv.halko.app.provider.Chapter> get() = attempt.chapters
    override val subtitles: List<SubtitleTrack> = SiloPlaybackRequests.sidecars(plan, http::absolute)
    override val qualities: List<QualityOption> = plan.availableQualities.map { q ->
        QualityOption(
            label = q.label,
            name = q.displayName?.takeIf { it.isNotBlank() } ?: if (q.preservesSource) "Original" else q.label,
            height = q.height,
            bitrateKbps = q.bitrateKbps,
            original = q.preservesSource,
        )
    }

    /** Silo's previews are on the source timeline, like everything else the player now sees. */
    override suspend fun remoteCommands(handle: suspend (tv.halko.app.provider.RemoteCommand) -> Boolean) =
        attempt.control.run(handle)

    override suspend fun seekPreviews(): tv.halko.app.provider.SeekPreviews? {
        if (attempt.contentId.isEmpty()) return null
        val t = http.get("/api/v2/watch/${attempt.contentId}/trickplay", mapOf("file_id" to attempt.start.fileId), SiloTrickplay.serializer())
        return SiloPlaybackRequests.previews(t, http::absolute, 0)
    }

    override suspend fun canSearchSubtitles(): Boolean =
        http.get("/api/v2/subtitles/providers/status", emptyMap(), SubtitleProviderStatus.serializer()).enabled

    override suspend fun searchSubtitles(languages: List<String>): List<SubtitleResult> {
        val body = SiloJson.encodeToString(SubtitleSearchBody.serializer(), SubtitleSearchBody(attempt.start.fileId, languages))
        return http.post("/api/v2/subtitles/search", body, SubtitleSearchResults.serializer()).results.map { r ->
            SubtitleResult(
                id = r.id,
                provider = r.provider,
                language = r.language,
                release = r.releaseName,
                format = r.format.takeIf { it.isNotBlank() },
                score = r.score,
                downloads = r.downloads,
                hearingImpaired = r.hearingImpaired,
            )
        }
    }

    override suspend fun addSubtitle(result: SubtitleResult, positionMs: Long): Pair<PlaybackSession, String>? {
        val body = SubtitleDownloadBody(
            mediaFileId = attempt.start.fileId,
            provider = result.provider,
            subtitleId = result.id,
            language = result.language,
            releaseName = result.release,
            score = result.score,
            hearingImpaired = result.hearingImpaired,
        )
        val stored = http.post("/api/v2/subtitles/download", SiloJson.encodeToString(SubtitleDownloadBody.serializer(), body), SubtitleDownloadResult.serializer())
            .subtitle.id.toLongOrNull() ?: return null
        return showStored(stored, positionMs)
    }

    override suspend fun aiSubtitleKinds(): Set<AiSubtitleKind> {
        val status = http.get("/api/v2/subtitles/ai/status", emptyMap(), SubtitleAiStatus.serializer())
        return buildSet {
            if (status.enabled && translationSource(null) != null) add(AiSubtitleKind.TRANSLATE)
            if (status.enabled && status.transcribeEnabled) add(AiSubtitleKind.TRANSCRIBE)
        }
    }

    override suspend fun createSubtitles(kind: AiSubtitleKind, language: String, positionMs: Long, progress: (Float) -> Unit): String? {
        val body = when (kind) {
            AiSubtitleKind.TRANSLATE -> {
                val source = translationSource(language) ?: throw ProviderException("This file has no subtitles to translate.")
                SubtitleAiCreate(attempt.start.fileId, "translate", source.combinedIndex ?: return null, source.language.orEmpty(), language, 0.0)
            }
            // Written from the default audio, from where the viewer is, in the language asked for.
            AiSubtitleKind.TRANSCRIBE ->
                SubtitleAiCreate(attempt.start.fileId, "transcribe_translate", -1, "", language, positionMs.coerceAtLeast(0) / 1000.0)
        }
        val deadline = System.nanoTime() + AI_MAX_MS * 1_000_000
        var job = http.post("/api/v2/subtitles/ai/translate", SiloJson.encodeToString(SubtitleAiCreate.serializer(), body), SubtitleAiJobEnvelope.serializer()).job
        while (true) {
            when (job.status) {
                "completed" -> return job.resultSubtitleId ?: throw ProviderException("The server finished without a subtitle.")
                "failed", "cancelled", "canceled", "expired", "error" ->
                    throw ProviderException(job.errorMessage?.takeIf { it.isNotBlank() } ?: "The server couldn't make the subtitles.")
            }
            if (System.nanoTime() - deadline > 0) throw ProviderException("The server took too long to make the subtitles.")
            progress(job.progress.toFloat().coerceIn(0f, 1f))
            kotlinx.coroutines.delay(AI_POLL_MS)
            job = http.get("/api/v2/subtitles/ai/jobs/${job.id}", emptyMap(), SubtitleAiJobEnvelope.serializer()).job
        }
    }

    override suspend fun showSubtitle(key: String, positionMs: Long): Pair<PlaybackSession, String>? =
        key.toLongOrNull()?.let { showStored(it, positionMs) }

    /** A text subtitle to translate into [target]: English first, then any other language the server knows. */
    private fun translationSource(target: String?): SubtitleItem? = plan.subtitle?.inventory.orEmpty()
        .filter { !it.unplayable && it.combinedIndex != null && it.codec?.lowercase() !in IMAGE_CODECS }
        .filter { target == null || it.language?.substringBefore('-')?.lowercase() != target }
        .sortedByDescending { it.language?.startsWith("en") == true }
        .firstOrNull()

    /** Shows the server's stored subtitle [stored], re-planning when the current plan doesn't list it. */
    private suspend fun showStored(stored: Long, positionMs: Long): Pair<PlaybackSession, String>? {
        // Silo lists downloaded subtitles last, oldest first, as `file:{id}:subtitle:{ordinal}`: the new one comes
        // after everything the current plan lists. A track change to it re-plans with it in the inventory.
        val inventory = plan.subtitle?.inventory.orEmpty()
        // The server keeps one copy of a subtitle; one already listed needs no new plan.
        inventory.firstOrNull { it.storedSubtitleId == stored }?.let { known ->
            return if (subtitles.any { it.id == known.trackId }) this to known.trackId else null
        }
        val prefix = inventory.firstOrNull()?.trackId?.substringBeforeLast(':') ?: "file:${attempt.start.fileId}:subtitle"
        val wanted = TrackIdentity("$prefix:${inventory.size}", inventory.size)
        val next = replanAs("track_change", positionMs, SelectedTracks(wanted)) as? SiloPlaybackSession ?: return null
        val track = next.plan.subtitle?.inventory?.firstOrNull { it.storedSubtitleId == stored }?.trackId ?: return null
        return next.takeIf { s -> s.subtitles.any { it.id == track } }?.let { it to track }
    }

    private suspend fun replanAs(operation: String, positionMs: Long, tracks: SelectedTracks = SelectedTracks()): PlaybackSession? {
        val body = ReplanBody(
            operation = operation,
            installationId = attempt.start.installationId,
            playbackAttemptId = attempt.start.playbackAttemptId,
            replanRequestId = UUID.randomUUID().toString(),
            failedPlanId = plan.planId,
            planAttemptId = planAttemptId,
            planAttemptKey = plan.planAttemptKey,
            attemptedPlanKeys = attempt.attemptedKeys.takeLast(MAX_ATTEMPTED_KEYS),
            attemptCount = 1,
            positionSeconds = positionMs.coerceAtLeast(0) / 1000.0,
            qualityPreference = attempt.quality,
            bandwidthCapKbps = attempt.start.bandwidthCapKbps,
            clientCapabilities = attempt.start.clientCapabilities,
            clientPlaybackContext = attempt.start.clientPlaybackContext,
            selectedTracks = tracks,
        )
        val decision = http.post(
            "/api/v2/playback/${attempt.sessionId}/replan",
            SiloJson.encodeToString(ReplanBody.serializer(), body),
            Decision.serializer(),
        )
        val next = decision.playbackPlan?.takeIf { decision.outcome == "playable" } ?: return null
        return attempt.session(next)
    }

    override suspend fun replan(change: Replan): PlaybackSession? {
        val failure = change as? Replan.Failure
        if (failure != null && ++attempt.failures > MAX_RECOVERIES) return null
        val body = ReplanBody(
            operation = when (change) {
                // A track change that changes nothing keeps the route; a progressive remux reopens by seeking.
                is Replan.Reconnect -> if (plan.delivery == PROGRESSIVE_REMUX) "seek_reanchor" else "track_change"
                is Replan.Seek -> "seek_reanchor"
                is Replan.Quality -> "quality_change"
                is Replan.Failure -> "failure_recovery"
            },
            installationId = attempt.start.installationId,
            playbackAttemptId = attempt.start.playbackAttemptId,
            replanRequestId = UUID.randomUUID().toString(),
            failedPlanId = plan.planId,
            planAttemptId = planAttemptId,
            planAttemptKey = plan.planAttemptKey,
            attemptedPlanKeys = attempt.attemptedKeys.takeLast(MAX_ATTEMPTED_KEYS),
            attemptCount = attempt.failures.coerceIn(1, MAX_RECOVERIES),
            positionSeconds = change.positionMs.coerceAtLeast(0) / 1000.0,
            qualityPreference = (change as? Replan.Quality)?.label ?: attempt.quality,
            failure = failure?.let { FailureBody(it.classification, it.message?.take(200)) },
            bandwidthCapKbps = attempt.start.bandwidthCapKbps,
            clientCapabilities = attempt.start.clientCapabilities,
            clientPlaybackContext = attempt.start.clientPlaybackContext,
            // A track change that names no subtitle turns them off, so name the one showing.
            selectedTracks = (if (change is Replan.Reconnect) shownSubtitle() else null) ?: SelectedTracks(),
        )
        val decision = http.post(
            "/api/v2/playback/${attempt.sessionId}/replan",
            SiloJson.encodeToString(ReplanBody.serializer(), body),
            Decision.serializer(),
        )
        val next = decision.playbackPlan?.takeIf { decision.outcome == "playable" } ?: return null
        if (change is Replan.Quality) attempt.quality = change.label
        return attempt.session(next)
    }

    override val canReconnect: Boolean get() = true

    private fun shownSubtitle(): SelectedTracks? {
        val subtitle = plan.subtitle?.takeIf { it.mode != "off" } ?: return null
        val id = subtitle.trackId ?: return null
        return SelectedTracks(TrackIdentity(id, subtitle.inventory.firstOrNull { it.trackId == id }?.combinedIndex))
    }

    override suspend fun reportProgress(positionMs: Long, durationMs: Long, state: PlayerState) {
        val body = ProgressBody(
            installationId = attempt.start.installationId,
            sequence = attempt.sequence.incrementAndGet(),
            position = positionMs.coerceAtLeast(0) / 1000.0,
            isPaused = state == PlayerState.PAUSED || state == PlayerState.STOPPED,
        )
        http.send("POST", "/api/v2/playback/${attempt.sessionId}/progress", SiloJson.encodeToString(ProgressBody.serializer(), body))
    }

    override suspend fun stop(positionMs: Long, durationMs: Long) {
        if (leftNearTheStart(positionMs, durationMs)) clearResumePoint()
        val body = StopBody(
            installationId = attempt.start.installationId,
            stopId = UUID.randomUUID().toString(),
            position = positionMs.coerceAtLeast(0) / 1000.0,
            sequence = attempt.sequence.incrementAndGet(),
        )
        http.send("DELETE", "/api/v2/playback/${attempt.sessionId}", SiloJson.encodeToString(StopBody.serializer(), body))
    }

    /**
     * Silo keeps no progress for a stop in the first part of a title (5 % unless its settings say otherwise), so a
     * play started from the beginning and left there would leave the resume point from before in place.
     */
    private fun leftNearTheStart(positionMs: Long, durationMs: Long): Boolean {
        val runtime = durationMs.takeIf { it > 0 } ?: this.durationMs ?: return false
        val floor = runtime * RESUME_FLOOR
        return (attempt.start.startPosition ?: 0.0) * 1000 < floor && positionMs < floor
    }

    /** Clears the stored resume point before the stop; a server without the call keeps it, as before. */
    private suspend fun clearResumePoint() {
        if (attempt.contentId.isEmpty()) return
        try {
            http.send("DELETE", "/api/v2/progress/${attempt.contentId}/position")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // The stop still goes.
        }
    }

    private companion object {
        /** Under this share of the runtime, Silo's default settings keep no resume point. */
        const val RESUME_FLOOR = 0.05
        /** The protocol bounds a recovery chain at 8 attempts and 16 remembered keys. */
        const val MAX_RECOVERIES = 8
        const val MAX_ATTEMPTED_KEYS = 16
        const val AI_POLL_MS = 3_000L

        /** How long a subtitle job may run before the wait gives up: a whole film's transcription fits well inside it. */
        const val AI_MAX_MS = 90 * 60_000L
        /** Picture subtitles, which can't be translated as text. */
        val IMAGE_CODECS = setOf("pgs", "hdmv_pgs_subtitle", "dvd_subtitle", "dvdsub", "dvb_subtitle", "vobsub")
    }
}

/** Revokes this sign-in's login session. A server that can't be reached keeps it until it expires. */
internal suspend fun siloSignOut(http: SiloHttp) {
    try {
        http.send("POST", "/api/v2/auth/logout")
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // Nothing to do: the server is being removed either way.
    }
}
