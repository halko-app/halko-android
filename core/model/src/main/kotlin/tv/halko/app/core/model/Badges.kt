// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/** Short HDR badge for a poster: "DV", "HDR10+", "HDR10", "HLG" or "HDR"; null for SDR or unknown. */
fun hdrBadge(raw: String?): String? {
    val s = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        "dolby" in s || "dovi" in s || s == "dv" -> "DV"
        "hdr10+" in s || "hdr10plus" in s || "hdr10 plus" in s -> "HDR10+"
        "hdr10" in s || "smpte2084" in s || "pq" == s -> "HDR10"
        "hlg" in s || "arib-std-b67" in s -> "HLG"
        "sdr" in s -> null
        "hdr" in s -> "HDR"
        else -> null
    }
}

/**
 * Short audio badge: "Atmos" and "DTS:X" on their own (they say it all), otherwise the codec with the layout
 * ("TrueHD 7.1", "DD+ 5.1"). [channels] may be "7.1" or a channel count ("8").
 */
fun audioBadge(codec: String?, channels: String? = null): String? {
    val c = codec?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    if (c != null && "atmos" in c) return "Atmos"
    if (c != null && ("dts:x" in c || "dts-x" in c || "dtsx" in c)) return "DTS:X"
    val name = when {
        c == null -> null
        "truehd" in c -> "TrueHD"
        "eac3" in c || "e-ac-3" in c || "dd+" in c || "ddp" in c -> "DD+"
        "ac3" in c || "ac-3" in c || c == "dd" -> "DD"
        "ma" == c || "dts-hd ma" in c || "dts-hd" in c -> "DTS-HD"
        "dts" in c || "dca" in c -> "DTS"
        "flac" in c -> "FLAC"
        "aac" in c -> "AAC"
        "opus" in c -> "Opus"
        "mp3" in c -> "MP3"
        "pcm" in c -> "PCM"
        else -> codec.trim().uppercase()
    }
    val layout = channels?.trim()?.takeIf { it.isNotEmpty() }?.let { ch ->
        ch.toIntOrNull()?.let { n ->
            when (n) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                8 -> "7.1"
                else -> null
            }
        } ?: ch.takeIf { '.' in it }
    }
    return listOfNotNull(name, layout).joinToString(" ").ifEmpty { null }
}

/** A show's airing status as a badge ("Returning", "Ended"…), from the server's raw value. */
fun showStatusLabel(status: String?): String? {
    val s = status?.trim()?.lowercase()?.replace(' ', '_')?.takeIf { it.isNotEmpty() } ?: return null
    return when (s) {
        "returning", "returning_series", "continuing" -> "Returning"
        "in_production" -> "In production"
        "upcoming", "planned" -> "Upcoming"
        "ended" -> "Ended"
        "cancelled", "canceled" -> "Cancelled"
        else -> s.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

/**
 * A resolution as a poster badge: 2160p and up "4K", 1440p "QHD", 1080p "FHD", 720p "HD", 576p and lower "SD".
 * Takes the server's label ("2160p", "1080i", "4K", "sd"…); anything it can't read is shown as given.
 */
fun resolutionBadge(label: String?): String? {
    val raw = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val l = raw.lowercase()
    val lines = when {
        l == "4k" || l == "uhd" || l == "8k" -> 2160
        l == "sd" -> 480
        l == "hd" -> 720
        l == "fhd" -> 1080
        else -> Regex("""^(\d{3,4})[pi]?$""").find(l)?.groupValues?.get(1)?.toInt() ?: return raw
    }
    return when {
        lines >= 2000 -> "4K"
        lines >= 1400 -> "QHD"
        lines >= 1000 -> "FHD"
        lines >= 700 -> "HD"
        else -> "SD"
    }
}

/** [title] without a trailing "(2026)" that repeats [year], for cards that show the year on its own line. */
fun titleWithoutYear(title: String, year: Int?): String {
    if (year == null) return title
    val suffix = "($year)"
    val t = title.trimEnd()
    return if (t.endsWith(suffix)) t.removeSuffix(suffix).trimEnd().ifEmpty { title } else title
}
