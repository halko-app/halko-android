// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import tv.halko.app.provider.SubtitlePreference

/** Picks tracks in a stream to match choices made against the server's track list. */
@OptIn(UnstableApi::class)
internal object PlayerTracks {
    /**
     * The [index]-th audio track in stream order, the same order the server lists them. When that track's language
     * disagrees with [language] (the stream was remuxed or transcoded), the first track in that language instead.
     */
    fun audioOverride(tracks: Tracks, index: Int, language: String?): TrackSelectionOverride? {
        val all = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> (0 until group.length).map { group to it } }
        val byIndex = all.getOrNull(index)
        val chosen = when {
            byIndex == null -> null
            language == null -> byIndex
            matches(byIndex.first.getTrackFormat(byIndex.second).language, language) -> byIndex
            else -> null
        } ?: language?.let { lang -> all.firstOrNull { (g, i) -> matches(g.getTrackFormat(i).language, lang) } }
        return chosen?.let { (group, i) -> TrackSelectionOverride(group.mediaTrackGroup, i) }
    }

    /** The subtitle tracks this device can show, each with what a [SubtitlePreference] weighs. */
    fun subtitles(tracks: Tracks): List<Pair<TrackSelectionOverride, SubtitlePreference.Track>> =
        tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
                val format = group.getTrackFormat(i)
                val label = format.label.orEmpty()
                TrackSelectionOverride(group.mediaTrackGroup, i) to SubtitlePreference.Track(
                    language = format.language,
                    forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 || label.contains("forced", ignoreCase = true),
                    hearingImpaired = format.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0 || label.contains("SDH"),
                    label = format.label,
                    // Media3 may hand over parsed cues, naming the file's own format under codecs.
                    bitmap = listOfNotNull(format.sampleMimeType, format.codecs).any { it in BITMAP_TYPES },
                )
            }
        }

    private val BITMAP_TYPES = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)

    /** "en" matches "eng", "en-US" and "en". */
    fun matches(trackLanguage: String?, wanted: String): Boolean {
        val track = trackLanguage?.lowercase()?.substringBefore('-') ?: return false
        val want = wanted.lowercase().substringBefore('-')
        if (track == want) return true
        return runCatching {
            java.util.Locale.forLanguageTag(track).isO3Language == java.util.Locale.forLanguageTag(want).isO3Language
        }.getOrDefault(false) || runCatching { java.util.Locale.forLanguageTag(track).isO3Language == want }.getOrDefault(false)
    }
}
