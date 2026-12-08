// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.ui.live.SettingRow

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerSettingsViewModel(private val repository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<PlayerSettings> =
        repository.player.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlayerSettings())

    private fun update(change: (PlayerSettings) -> PlayerSettings) {
        viewModelScope.launch { repository.updatePlayer(change) }
    }

    fun rows(s: PlayerSettings): List<SettingRow> = listOf(
        SettingRow("Play films and shows in", if (s.externalMedia) "Another app" else "Halko") {
            update { it.copy(externalMedia = !it.externalMedia) }
        },
        SettingRow("Play live TV in", if (s.externalLive) "Another app" else "Halko") {
            update { it.copy(externalLive = !it.externalLive) }
        },
        SettingRow("Skip intros and recaps", if (s.autoSkipIntro) "Automatically" else "Show a button") {
            update { it.copy(autoSkipIntro = !it.autoSkipIntro) }
        },
        SettingRow("Play the next episode", if (s.autoPlayNext) "After a 10-second countdown" else "Ask me") {
            update { it.copy(autoPlayNext = !it.autoPlayNext) }
        },
        SettingRow(
            "Cinema mode: trailers before a film",
            when (s.cinemaTrailers) {
                0 -> "Off"
                1 -> "1 trailer"
                else -> "${s.cinemaTrailers} trailers"
            },
        ) { update { it.copy(cinemaTrailers = (it.cinemaTrailers + 1) % (PlayerSettings.MAX_TRAILERS + 1)) } },
        SettingRow("Match the TV's refresh rate to the video", if (s.matchFrameRate) "On" else "Off") {
            update { it.copy(matchFrameRate = !it.matchFrameRate) }
        },
        SettingRow("Dolby and DTS audio passthrough", s.audioPassthrough.label) {
            update { it.copy(audioPassthrough = AudioPassthrough.entries[(it.audioPassthrough.ordinal + 1) % AudioPassthrough.entries.size]) }
        },
        tv.halko.app.ui.live.settingsGroup("Quality", qualityRows(s), value = QualityPlan.upToLabel(s.quality)),
        tv.halko.app.ui.live.settingsGroup("Subtitles", subtitleRows(s), value = SubtitleStyles.label(SubtitleStyles.SIZES, s.subtitleSize)),
    )

    /** Settings › Playback › Quality. */
    private fun qualityRows(s: PlayerSettings): List<SettingRow> = listOf(
        SettingRow("Highest quality", QualityPlan.upToLabel(s.quality)) {
            update { it.copy(quality = next(QualityPlan.HEIGHTS, it.quality)) }
        },
        SettingRow("Include 4K", if (s.allow4k) "On" else "Off") {
            update { it.copy(allow4k = !it.allow4k) }
        },
        SettingRow("Play the original file when possible", if (s.directPlay) "On" else "Off") {
            update { it.copy(directPlay = !it.directPlay) }
        },
        SettingRow("Convert on the server when a file can't play here", if (s.transcodeFallback) "On" else "Off") {
            update { it.copy(transcodeFallback = !it.transcodeFallback) }
        },
        SettingRow("Maximum bitrate", QualityPlan.bitrateLabel(s.maxBitrateKbps)) {
            update { it.copy(maxBitrateKbps = next(QualityPlan.BITRATES, it.maxBitrateKbps)) }
        },
    )

    private fun next(choices: List<Int>, current: Int): Int =
        choices[(choices.indexOf(current).coerceAtLeast(0) + 1) % choices.size]

    /** Settings › Playback › Subtitles. */
    private fun subtitleRows(s: PlayerSettings): List<SettingRow> = listOf(
        SettingRow("Use your Silo profile's subtitle choices", if (s.subtitleChoiceFromServer) "On" else "Off") {
            update { it.copy(subtitleChoiceFromServer = !it.subtitleChoiceFromServer) }
        },
        SettingRow("Use your Silo profile's subtitle style", if (s.subtitleFromServer) "On" else "Off") {
            update { it.copy(subtitleFromServer = !it.subtitleFromServer) }
        },
        SettingRow("Size", SubtitleStyles.label(SubtitleStyles.SIZES, s.subtitleSize)) {
            update { it.copy(subtitleSize = (it.subtitleSize + 1) % SubtitleStyles.SIZES.size) }
        },
        SettingRow("Colour", SubtitleStyles.label(SubtitleStyles.COLOURS, s.subtitleColour)) {
            update { it.copy(subtitleColour = (it.subtitleColour + 1) % SubtitleStyles.COLOURS.size) }
        },
        SettingRow("Background", SubtitleStyles.label(SubtitleStyles.BACKGROUNDS, s.subtitleBackground)) {
            update { it.copy(subtitleBackground = (it.subtitleBackground + 1) % SubtitleStyles.BACKGROUNDS.size) }
        },
        SettingRow("Edge", SubtitleStyles.label(SubtitleStyles.EDGES, s.subtitleEdge)) {
            update { it.copy(subtitleEdge = (it.subtitleEdge + 1) % SubtitleStyles.EDGES.size) }
        },
        SettingRow("Use the subtitle file's own styling", if (s.subtitleFileStyles) "On" else "Off") {
            update { it.copy(subtitleFileStyles = !it.subtitleFileStyles) }
        },
    )
}
