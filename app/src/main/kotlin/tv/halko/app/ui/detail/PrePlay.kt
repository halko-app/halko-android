// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import tv.halko.app.core.model.MediaVersion
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.channelLayout
import tv.halko.app.core.model.codecName
import tv.halko.app.player.PlayOptions

/** One choice in a pre-play menu and what picking it does to the options. */
data class PrePlayChoice(val label: String, val selected: Boolean, val apply: (PlayOptions) -> PlayOptions)

/** A pre-play menu (Version, Audio, Subtitles, Quality) with the current choice's name. */
data class PrePlayMenu(val title: String, val current: String, val choices: List<PrePlayChoice>)

/**
 * The menus shown under a playable title's actions. Version appears only with several files, Audio only with
 * several tracks, Subtitles when the file has any; Quality always.
 */
fun prePlayMenus(details: TitleDetails?, o: PlayOptions): List<PrePlayMenu> {
    val versions = details?.versions.orEmpty()
    val versionIndex = o.version?.takeIf { it in versions.indices } ?: 0
    val version = versions.getOrNull(versionIndex)
    val menus = ArrayList<PrePlayMenu>()

    if (versions.size > 1) {
        val choices = versions.mapIndexed { i, v ->
            // A different file has different tracks: reset the track choices with it.
            PrePlayChoice(versionLabel(v, i), i == versionIndex) { it.copy(version = i, audio = null, audioLanguage = null, subtitle = null, subtitleLanguage = null) }
        }
        menus += PrePlayMenu("Version", versionLabel(versions[versionIndex], versionIndex), choices)
    }

    val audio = version?.audio.orEmpty()
    if (audio.size > 1) {
        val current = o.audio?.takeIf { it in audio.indices }
        val choices = listOf(PrePlayChoice("Default", current == null) { it.copy(audio = null, audioLanguage = null) }) +
            audio.mapIndexed { i, a -> PrePlayChoice(a.label, i == current) { it.copy(audio = i, audioLanguage = a.language) } }
        menus += PrePlayMenu("Audio", current?.let { audio[it].label } ?: "Default", choices)
    }

    val subtitles = version?.subtitles.orEmpty()
    if (subtitles.isNotEmpty()) {
        val current = o.subtitle?.takeIf { it in subtitles.indices && !o.subtitlesOff }
        val choices = listOf(
            PrePlayChoice("Automatic", !o.subtitlesOff && current == null) { it.copy(subtitle = null, subtitleLanguage = null, subtitlesOff = false) },
            PrePlayChoice("Off", o.subtitlesOff) { it.copy(subtitle = null, subtitleLanguage = null, subtitlesOff = true) },
        ) + subtitles.mapIndexed { i, s ->
            PrePlayChoice(s.label, i == current) { it.copy(subtitle = i, subtitleLanguage = s.language, subtitlesOff = false) }
        }
        val currentLabel = when {
            o.subtitlesOff -> "Off"
            current != null -> subtitles[current].label
            else -> "Automatic"
        }
        menus += PrePlayMenu("Subtitles", currentLabel, choices)
    }

    menus += PrePlayMenu(
        "Quality",
        PlayOptions.qualityLabel(o.maxBitrateKbps),
        PlayOptions.QUALITIES.map { (kbps, label) -> PrePlayChoice(label, o.maxBitrateKbps == kbps) { it.copy(maxBitrateKbps = kbps) } },
    )
    return menus
}

/** "Director's Cut · 4K Dolby Vision", "1080p · DTS-HD MA 7.1", or "Version 2". */
fun versionLabel(v: MediaVersion, index: Int): String {
    val picture = listOfNotNull(v.resolutionLabel, v.videoRange.label).joinToString(" ").takeIf { it.isNotEmpty() }
    val sound = v.audio.firstOrNull()?.let { a ->
        listOfNotNull(a.codec?.let(::codecName), a.channels?.let(::channelLayout)).joinToString(" ").takeIf { it.isNotEmpty() }
    }
    return listOfNotNull(v.label, picture, sound).joinToString(" · ").ifEmpty { "Version ${index + 1}" }
}
