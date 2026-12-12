// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import java.util.Locale

/** Which subtitles a server profile wants for a title, and the rules for picking a track from them. */
data class SubtitlePreference(
    val mode: Mode = Mode.AUTO,
    /** BCP 47 or ISO 639 code; null when none is set, empty when the profile chose no subtitles. */
    val language: String? = null,
    /** Show the audio language's forced track (signs and foreign dialogue) when no full subtitles are on. */
    val showForced: Boolean = true,
    /** The track the profile last chose on this title. */
    val lastTrack: Track? = null,
) {
    enum class Mode { AUTO, ALWAYS, OFF }

    /** One subtitle track, as far as choosing between them goes. */
    data class Track(
        val language: String?,
        val forced: Boolean = false,
        val hearingImpaired: Boolean = false,
        val label: String? = null,
        /** Picture subtitles, which ignore the subtitle style. */
        val bitmap: Boolean = false,
    )

    /**
     * The index in [tracks] to turn on while audio in [audioLanguage] plays; null for no subtitles.
     *
     * Auto: audio already in the subtitle language needs only that language's forced track; any other audio gets the
     * subtitle language's best full track. With no subtitle language set, only forced tracks show.
     */
    fun choose(tracks: List<Track>, audioLanguage: String?): Int? {
        fun forced(): Int? {
            val audio = known(audioLanguage) ?: return null
            if (!showForced) return null
            return best(tracks.indices.filter { tracks[it].forced }, tracks, audio, null)
        }
        if (mode == Mode.OFF) return forced()
        lastTrack?.let { last -> tracks.indices.firstOrNull { same(tracks[it], last) }?.let { return it } }
        if (mode == Mode.ALWAYS) return known(language)?.let { best(tracks.indices.toList(), tracks, it, lastTrack) }
        if (language == "") return null
        val wanted = known(language)
        if (wanted == null || base(wanted) == known(audioLanguage)?.let(::base)) return forced()
        return best(tracks.indices.toList(), tracks, wanted, lastTrack) ?: forced()
    }

    /**
     * Among [indices], prefer full tracks, then the closest language (exact tag, then the bare language, then another variant), then the track
     * most like [last], then a text track without hearing-impaired extras, in the order listed.
     */
    private fun best(indices: List<Int>, tracks: List<Track>, language: String, last: Track?): Int? =
        indices.mapNotNull { i -> rank(tracks[i].language, language)?.let { i to it } }
            .minWithOrNull(
                compareBy<Pair<Int, Int>> { tracks[it.first].forced }
                    .thenBy { it.second }
                    .thenByDescending { likeness(tracks[it.first], last) }
                    .thenBy { penalty(tracks[it.first]) }
                    .thenBy { it.first },
            )?.first

    private fun penalty(t: Track) = (if (t.hearingImpaired) 2 else 0) + (if (t.bitmap) 1 else 0)

    private fun likeness(t: Track, last: Track?): Int {
        if (last == null) return 0
        return (if (t.forced == last.forced) 2 else 0) + (if (t.hearingImpaired == last.hearingImpaired) 2 else 0) +
            (if (t.label.orEmpty().equals(last.label.orEmpty(), ignoreCase = true)) 1 else 0)
    }

    private fun same(t: Track, last: Track): Boolean =
        !last.label.isNullOrBlank() && t.label.equals(last.label, ignoreCase = true) &&
            known(t.language)?.let(::base) == known(last.language)?.let(::base) &&
            t.forced == last.forced && t.hearingImpaired == last.hearingImpaired

    private fun rank(candidate: String?, wanted: String): Int? {
        val have = known(candidate) ?: return null
        return when {
            have == wanted -> 0
            base(have) != base(wanted) -> null
            '-' in have -> 2
            else -> 1
        }
    }

    private companion object {
        /** ISO 639-2 codes, including the bibliographic ones, to their two-letter form. */
        val SHORT: Map<String, String> = Locale.getISOLanguages().mapNotNull { two ->
            runCatching { Locale.forLanguageTag(two).isO3Language }.getOrNull()?.takeIf { it.length == 3 }?.let { it to two }
        }.toMap() + mapOf(
            "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl",
            "fre" to "fr", "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi",
            "may" to "ms", "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
        )

        /** A language tag with its first part in two letters where there is one; null when unknown. */
        fun known(tag: String?): String? {
            val parts = tag?.trim()?.lowercase()?.replace('_', '-')?.split('-') ?: return null
            val first = parts.first().takeIf { it.isNotEmpty() && it != "und" } ?: return null
            return (listOf(SHORT[first] ?: first) + parts.drop(1)).joinToString("-")
        }

        fun base(tag: String) = tag.substringBefore('-')
    }
}
