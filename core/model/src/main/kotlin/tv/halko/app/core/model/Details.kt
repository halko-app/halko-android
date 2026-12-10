// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.Serializable

/** Everything a title page shows beyond the card: ratings, credits and the files' media information. */
@Serializable
data class TitleDetails(
    val ratings: List<Rating> = emptyList(),
    val genres: List<String> = emptyList(),
    val studio: String? = null,
    val tagline: String? = null,
    /** ISO date, e.g. 2026-03-14. */
    val releaseDate: String? = null,
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val versions: List<MediaVersion> = emptyList(),
    /** The title's trailer: a video on the server when there is one, otherwise on YouTube. */
    val trailer: Trailer? = null,
    /** Behind the scenes, deleted scenes, featurettes, interviews and trailers on the server, each playable. */
    val extras: List<Extra> = emptyList(),
)

/** One extra: played like any title through [ref]. [kind] is a label such as "Behind the scenes". */
@Serializable
data class Extra(
    val ref: MediaRef,
    val title: String,
    val kind: String? = null,
    val durationMs: Long? = null,
    val thumb: String? = null,
)

/** "behindTheScenes", "deleted_scene" or "Featurette" as a label people read ("Behind the scenes"). */
fun extraKindLabel(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val words = raw.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ').trim().lowercase()
    return when (words) {
        "scene or sample", "scene" -> "Scene"
        "behind the scenes" -> "Behind the scenes"
        "deleted scene" -> "Deleted scene"
        else -> words.replaceFirstChar { it.uppercase() }
    }
}

/** Exactly one of [ref] (played like any title) or [youtubeId] (opened in the YouTube app or browser) is set. */
@Serializable
data class Trailer(val ref: MediaRef? = null, val youtubeId: String? = null)

@Serializable
data class Rating(val source: Source, val value: Float) {
    /** IMDb and TMDB use 0–10; Rotten Tomatoes and Metacritic use percentages. */
    enum class Source(val label: String, val percent: Boolean) {
        IMDB("IMDb", false),
        RT_CRITIC("Rotten Tomatoes", true),
        RT_AUDIENCE("RT Audience", true),
        TMDB("TMDB", false),
        METACRITIC("Metacritic", true),
        /** Letterboxd's average, out of 5. */
        LETTERBOXD("Letterboxd", false),
        TRAKT("Trakt", true),
    }

    val display: String get() = if (source.percent) "${value.toInt()}%" else "%.1f".format(value)

    /** The score on a common scale, to compare services. */
    val outOfTen: Float
        get() = when {
            source.percent -> value / 10f
            source == Source.LETTERBOXD -> value * 2f
            else -> value
        }

    /** Rotten Tomatoes "fresh" is 60% and above. */
    val fresh: Boolean get() = source.percent && value >= 60f
}

@Serializable
data class CastMember(val name: String, val role: String? = null, val photo: String? = null)

/** One playable file of a title. */
@Serializable
data class MediaVersion(
    /** Edition or version name, e.g. "Director's Cut", when the server has one. */
    val label: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val videoCodec: String? = null,
    val videoRange: VideoRange = VideoRange.SDR,
    val frameRate: String? = null,
    val bitDepth: Int? = null,
    val container: String? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val durationMs: Long? = null,
    val audio: List<AudioInfo> = emptyList(),
    val subtitles: List<SubtitleInfo> = emptyList(),
) {
    /** "4K", "1080p", "720p", "SD". */
    val resolutionLabel: String?
        get() {
            val w = width ?: 0
            val h = height ?: 0
            return when {
                w >= 3200 || h >= 2000 -> "4K"
                w >= 1800 || h >= 1000 -> "1080p"
                w >= 1200 || h >= 700 -> "720p"
                w > 0 || h > 0 -> "SD"
                else -> null
            }
        }
}

@Serializable
enum class VideoRange(val label: String?) { SDR(null), HDR10("HDR10"), HDR10_PLUS("HDR10+"), DOLBY_VISION("Dolby Vision"), HLG("HLG") }

@Serializable
data class AudioInfo(val language: String? = null, val codec: String? = null, val channels: Int? = null, val title: String? = null) {
    /** "English · EAC3 5.1" */
    val label: String
        get() = listOfNotNull(
            title?.let(::trackName) ?: language?.let(::languageName),
            listOfNotNull(codec?.let(::codecName), channels?.let(::channelLayout)).joinToString(" ").takeIf { it.isNotEmpty() },
        ).joinToString(" · ").ifEmpty { "Audio" }
}

@Serializable
data class SubtitleInfo(val language: String? = null, val codec: String? = null, val forced: Boolean = false, val external: Boolean = false) {
    val label: String
        get() = listOfNotNull(languageName(language), codec?.let(::subtitleFormat), "Forced".takeIf { forced }, "External".takeIf { external })
            .joinToString(" · ")
}

/** Friendly codec names: "eac3" → "Dolby Digital+", "dca"/"dts" → "DTS"… */
fun codecName(codec: String): String = when (codec.lowercase()) {
    "ac3" -> "Dolby Digital"
    "eac3" -> "Dolby Digital+"
    "truehd" -> "Dolby TrueHD"
    "dca", "dts" -> "DTS"
    "dts-hd ma", "dtshd" -> "DTS-HD MA"
    "aac" -> "AAC"
    "flac" -> "FLAC"
    "opus" -> "Opus"
    "mp3" -> "MP3"
    "h264", "avc" -> "H.264"
    "hevc", "h265" -> "HEVC"
    "av1" -> "AV1"
    "vp9" -> "VP9"
    "mpeg2video" -> "MPEG-2"
    else -> codec.uppercase()
}

fun channelLayout(channels: Int): String = when (channels) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channels ch"
}

/** "en" and "eng" as "English"; a name a server already wrote out stays as it is. */
fun languageName(language: String?): String {
    val raw = language?.trim().orEmpty()
    if (raw.isEmpty() || raw.equals("und", ignoreCase = true)) return "Unknown"
    if (!raw.matches(LANGUAGE_CODE)) return raw
    val code = raw.replace('_', '-')
    val base = code.substringBefore('-').lowercase()
    val locale = java.util.Locale.forLanguageTag(BIBLIOGRAPHIC[base]?.let { it + code.substring(base.length) } ?: code)
    // Three-letter codes Java doesn't know come back as they were.
    return locale.getDisplayName().takeIf { it.isNotBlank() && !it.equals(raw, ignoreCase = true) } ?: raw
}

/** The older three-letter codes video files use, which Java doesn't know. */
private val BIBLIOGRAPHIC = mapOf(
    "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl", "fre" to "fr",
    "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi", "may" to "ms", "per" to "fa",
    "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
)

private val LANGUAGE_CODE = Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})*")

/** Subtitle formats as people know them. */
fun subtitleFormat(codec: String): String = when (codec.lowercase()) {
    "subrip", "srt" -> "SRT"
    "hdmv_pgs_subtitle", "pgssub", "pgs" -> "PGS"
    "dvd_subtitle", "dvdsub", "vobsub" -> "VobSub"
    "dvb_subtitle", "dvbsub" -> "DVB"
    "webvtt", "vtt" -> "WebVTT"
    "mov_text", "tx3g" -> "Timed text"
    else -> codec.uppercase()
}

/**
 * What an audio track's title says beyond its format. Some files carry the codec's own long name there
 * ("ATSC A/52B (AC-3, E-AC-3)"), or its rates after a name or alone ("Commentary / Dolby Digital / 2.0 / 48 kHz / 192 kbps").
 */
internal fun trackName(title: String): String? {
    if (title.startsWith("ATSC A/52")) return null
    if (!title.contains("kbps")) return title
    return title.split(" / ").filterNot { it.trim().matches(FORMAT_PART) }.joinToString(" / ").ifBlank { null }
}

private val FORMAT_PART = Regex(
    "(dolby|dts|true ?hd|e-?ac-?3|ac-?3|l?pcm|aac|flac|opus|mp3|mono|stereo).*|\\d\\.\\d( ?ch.*)?|\\d+ ?(ch|channels)|" +
        "[\\d.]+ ?k?hz|\\d+ ?kbps|\\d+[- ]bit|dn ?-?\\d+ ?db|.*\\d+ ?kbps\\)?",
    RegexOption.IGNORE_CASE,
)
