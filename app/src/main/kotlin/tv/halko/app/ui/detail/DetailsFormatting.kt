// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import java.time.LocalDate
import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.channelLayout
import tv.halko.app.core.model.codecName

/** Short chips for the main version: "4K", "Dolby Vision", "HEVC", "TrueHD 7.1", "58 Mbps", "45.2 GB". */
fun MediaVersion.chips(): List<String> = listOfNotNull(
    resolutionLabel,
    videoRange.label,
    videoCodec?.let(::codecName),
    audio.firstOrNull()?.let { a ->
        listOfNotNull(a.codec?.let(::codecName), a.channels?.let(::channelLayout)).joinToString(" ").takeIf { it.isNotEmpty() }
    },
    bitrateKbps?.let { if (it >= 1000) "%.0f Mbps".format(it / 1000.0) else "$it kbps" },
    sizeBytes?.let(::formatSize),
)

/** Full lines for the media information section. */
fun MediaVersion.infoLines(): List<Pair<String, String>> = listOfNotNull(
    label?.let { "Edition" to it },
    "Video" to listOfNotNull(
        listOfNotNull(width, height).takeIf { it.size == 2 }?.joinToString("×"),
        videoCodec?.let(::codecName),
        videoRange.label,
        bitDepth?.let { "$it-bit" },
        frameRate?.let { "$it fps" },
    ).joinToString(" · ").ifEmpty { "Unknown" },
    container?.let { "Container" to it.uppercase() },
    bitrateKbps?.let { "Bitrate" to "%,d kbps".format(it) },
    sizeBytes?.let { "File size" to formatSize(it) },
    audio.takeIf { it.isNotEmpty() }?.let { "Audio" to it.joinToString("\n") { a -> a.label } },
    subtitles.takeIf { it.isNotEmpty() }?.let { "Subtitles" to subtitleLines(it).joinToString("\n") },
)

/**
 * A file's subtitles, one line a kind: "English, French · SRT". A file can carry dozens, and the same language several
 * times, so each language is named once a line.
 */
fun subtitleLines(subtitles: List<tv.halko.app.core.model.SubtitleInfo>): List<String> = subtitles
    .groupBy { Triple(it.codec?.let(::subtitleFormat), it.forced, it.external) }
    .map { (kind, tracks) ->
        val (format, forced, external) = kind
        listOfNotNull(
            tracks.map { languageName(it.language) }.distinct().joinToString(", "),
            format,
            "Forced".takeIf { forced },
            "External".takeIf { external },
        ).joinToString(" · ")
    }

/** "en" and "eng" as "English"; a name a server already wrote out stays as it is. */
internal fun languageName(language: String?): String {
    val raw = language?.trim().orEmpty()
    if (raw.isEmpty() || raw.equals("und", ignoreCase = true)) return "Unknown"
    if (!raw.matches(LANGUAGE_CODE)) return raw
    val locale = java.util.Locale.forLanguageTag(raw.replace('_', '-'))
    // Three-letter codes Java doesn't know come back as they were.
    return locale.getDisplayName().takeIf { it.isNotBlank() && !it.equals(raw, ignoreCase = true) } ?: raw
}

private val LANGUAGE_CODE = Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})*")

/** Subtitle formats as people know them. */
internal fun subtitleFormat(codec: String): String = when (codec.lowercase()) {
    "subrip", "srt" -> "SRT"
    "hdmv_pgs_subtitle", "pgssub", "pgs" -> "PGS"
    "dvd_subtitle", "dvdsub", "vobsub" -> "VobSub"
    "dvb_subtitle", "dvbsub" -> "DVB"
    "webvtt", "vtt" -> "WebVTT"
    "mov_text", "tx3g" -> "Timed text"
    else -> codec.uppercase()
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%,d KB".format(bytes / 1024)
}

/** "14 Mar 2026", in the device's language. */
fun TitleDetails.releaseLabel(): String? = releaseDate?.let { date ->
    runCatching { tv.halko.app.ui.common.DateWords.date(LocalDate.parse(date.take(10))) }.getOrNull()
}

/** The small uppercase line above the title: "MOVIE · STUDIO", "TV SERIES · NETWORK", or the show and episode. */
fun tv.halko.app.core.model.MediaItem.eyebrow(details: TitleDetails?): String {
    val kind = when (type) {
        tv.halko.app.core.model.MediaType.MOVIE -> "Movie"
        tv.halko.app.core.model.MediaType.SHOW -> "TV series"
        tv.halko.app.core.model.MediaType.SEASON -> listOfNotNull(showTitle, seasonNumber?.let { "Season $it" }).joinToString(" · ")
        tv.halko.app.core.model.MediaType.EPISODE -> listOfNotNull(
            showTitle,
            if (seasonNumber != null && episodeNumber != null) "Season $seasonNumber · Episode $episodeNumber" else null,
        ).joinToString(" · ")
        else -> ""
    }
    val studio = details?.studio?.takeIf { type == tv.halko.app.core.model.MediaType.MOVIE || type == tv.halko.app.core.model.MediaType.SHOW }
    return listOfNotNull(kind.takeIf { it.isNotEmpty() }, studio).joinToString(" · ").uppercase()
}

/** One fact about a title in the line under its name. An age rating is drawn as its own badge, so it is kept apart. */
sealed interface TitleFact {
    val text: String

    data class Plain(override val text: String) : TitleFact

    data class Rated(val rating: tv.halko.app.core.model.AgeRating) : TitleFact {
        override val text get() = rating.label
    }
}

internal fun plainFact(text: String?): TitleFact? = text?.takeIf { it.isNotBlank() }?.let { TitleFact.Plain(it) }

internal fun ratedFact(raw: String?, country: String?): TitleFact? =
    tv.halko.app.ui.common.readRating(raw, country)?.let { TitleFact.Rated(it) }

/** Facts under the title, each shown as a small badge: year, age rating, runtime, then the main file's picture and sound. */
fun heroBadges(item: tv.halko.app.core.model.MediaItem, details: TitleDetails?, country: String? = null): List<TitleFact> {
    val version = details?.versions?.firstOrNull()
    val audio = version?.audio?.firstOrNull()?.let { a ->
        listOfNotNull(a.codec?.let(::codecName), a.channels?.let(::channelLayout)).joinToString(" ").takeIf { it.isNotEmpty() }
    }
    return listOfNotNull(
        plainFact(item.year?.toString()),
        ratedFact(item.contentRating, country),
        plainFact(
            item.runtimeMs?.takeIf {
                it > 0 && item.type != tv.halko.app.core.model.MediaType.SHOW && item.type != tv.halko.app.core.model.MediaType.SEASON
            }?.let(::formatRuntime),
        ),
        plainFact(version?.resolutionLabel),
        plainFact(version?.videoRange?.label),
        plainFact(audio),
        plainFact(details?.versions?.size?.takeIf { it > 1 }?.let { "$it versions" }),
    )
}

/** "Directed by A · Written by B, C". */
fun TitleDetails.crewLine(): String? = listOfNotNull(
    directors.take(2).joinToString().takeIf { it.isNotEmpty() }?.let { "Directed by $it" },
    writers.take(2).joinToString().takeIf { it.isNotEmpty() }?.let { "Written by $it" },
).joinToString("  ·  ").takeIf { it.isNotEmpty() }
