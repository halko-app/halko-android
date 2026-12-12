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
import tv.halko.app.provider.passthroughAlternative as alternativeTrack

/** Picks tracks in a stream to match choices made against the server's track list. */
@OptIn(UnstableApi::class)
internal object PlayerTracks {
    /**
     * The [index]-th audio track in stream order, the same order the server lists them. When that track's language
     * disagrees with [language] (the stream was remuxed or transcoded), the first track in that language instead.
     */
    fun audioOverride(tracks: Tracks, index: Int, language: String?): TrackSelectionOverride? =
        override(tracks, C.TRACK_TYPE_AUDIO, index, language)

    /** The [index]-th subtitle track, found the same way as [audioOverride]; an untagged track is found by place alone. */
    fun textOverride(tracks: Tracks, index: Int, language: String?): TrackSelectionOverride? =
        override(tracks, C.TRACK_TYPE_TEXT, index, language)

    private fun override(tracks: Tracks, type: Int, index: Int, language: String?): TrackSelectionOverride? {
        val all = tracks.groups.filter { it.type == type }
            .flatMap { group -> (0 until group.length).map { group to it } }
        val chosen = pick(all.map { (g, i) -> g.getTrackFormat(i).language }, index, language) ?: return null
        val (group, i) = all[chosen]
        return TrackSelectionOverride(group.mediaTrackGroup, i)
    }

    /**
     * Where the [index]-th of the server's tracks sits among a stream's tracks, given each one's language: at [index]
     * when its language agrees with [language] (or no language was given), otherwise the first track in [language].
     */
    fun pick(languages: List<String?>, index: Int, language: String?): Int? {
        val atIndex = languages.getOrNull(index)
        if (index in languages.indices && (language == null || matches(atIndex, language))) return index
        return language?.let { lang -> languages.indexOfFirst { matches(it, lang) }.takeIf { it >= 0 } }
    }

    /** Whether a track's name says it is forced: "Forced", but not "Not forced" or "Non-forced". */
    fun labelSaysForced(label: String): Boolean =
        FORCED_WORD.containsMatchIn(label) && !NOT_FORCED.containsMatchIn(label)

    /** The subtitle tracks this device can show, each with what a [SubtitlePreference] weighs. */
    fun subtitles(tracks: Tracks): List<Pair<TrackSelectionOverride, SubtitlePreference.Track>> =
        tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
                val format = group.getTrackFormat(i)
                val label = format.label.orEmpty()
                TrackSelectionOverride(group.mediaTrackGroup, i) to SubtitlePreference.Track(
                    language = format.language,
                    forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 || labelSaysForced(label),
                    hearingImpaired = format.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0 || label.contains("SDH"),
                    label = format.label,
                    // Media3 may hand over parsed cues, naming the file's own format under codecs.
                    bitmap = listOfNotNull(format.sampleMimeType, format.codecs).any { it in BITMAP_TYPES },
                )
            }
        }

    /**
     * When the playing audio track ([playing], in stream order) is in a format the output can't take ([avoided]), a
     * track in the same language it takes as it is ([passthrough]); else null. Server codec names, Media3 MIME types.
     */
    fun passthroughAlternative(
        mimeTypes: List<String?>,
        languages: List<String?>,
        playing: Int,
        avoided: Set<String>,
        passthrough: Set<String>,
    ): Int? {
        if (avoided.isEmpty()) return null
        val request = tv.halko.app.provider.PlaybackRequest(
            videoCodecs = emptySet(), audioCodecs = emptySet(), containers = emptySet(),
            supportsHdr = false, supportsDolbyVision = false,
            audioPassthrough = passthrough, audioAvoided = avoided,
        )
        val tracks = mimeTypes.mapIndexed { i, mime -> tv.halko.app.provider.AudioStreamInfo(serverAudioName(mime), languages.getOrNull(i)) }
        return request.alternativeTrack(tracks, playing)
    }

    /** The overriding track for [passthroughAlternative] among the stream's audio tracks, or null. */
    fun passthroughOverride(tracks: Tracks, avoided: Set<String>, passthrough: Set<String>): TrackSelectionOverride? {
        if (avoided.isEmpty()) return null
        val all = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> (0 until group.length).map { group to it } }
        val playing = all.indexOfFirst { (g, i) -> g.isTrackSelected(i) }.takeIf { it >= 0 } ?: return null
        val chosen = passthroughAlternative(
            all.map { (g, i) -> g.getTrackFormat(i).sampleMimeType },
            all.map { (g, i) -> g.getTrackFormat(i).language },
            playing, avoided, passthrough,
        ) ?: return null
        val (group, i) = all[chosen]
        if (!group.isTrackSupported(i)) return null
        return TrackSelectionOverride(group.mediaTrackGroup, i)
    }

    /** A Media3 sound format by the codec name servers use for it; null when no server name matters here. */
    fun serverAudioName(mimeType: String?): String? = when (mimeType) {
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "dca"
        else -> null
    }

    // Letters only on either side, so "English_Forced" counts and "Unforced" doesn't; anything but letters may join a negation.
    private val FORCED_WORD = Regex("(?<![a-z])forced(?![a-z])", RegexOption.IGNORE_CASE)
    private val NOT_FORCED = Regex("(?<![a-z])(not|non)[^a-z]{0,3}forced(?![a-z])", RegexOption.IGNORE_CASE)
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
