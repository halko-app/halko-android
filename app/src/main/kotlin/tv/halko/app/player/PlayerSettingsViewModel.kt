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

/** The servers that keep a subtitle choice for each profile, which Halko can follow. */
val SUBTITLE_SERVERS: Set<String> = setOf(
    tv.halko.app.provider.silo.SiloSourceFactory.KIND,
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.JELLYFIN,
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.EMBY,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerSettingsViewModel(private val repository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<PlayerSettings> =
        repository.player.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlayerSettings())

    private fun update(change: (PlayerSettings) -> PlayerSettings) {
        viewModelScope.launch { repository.updatePlayer(change) }
    }

    /**
     * Settings › Playback, in headed groups with what people change first: episodes and films, picture and sound,
     * subtitles, a link to live streams' own settings ([onLiveStreams], on the Live TV & guide page), and last the
     * rarely changed choice of another app. [hasSilo] shows the subtitle rows that follow a Silo profile; [hasSubtitleServer] (Silo, Jellyfin or Emby) the one that follows the server's subtitle choices.
     */
    fun rows(s: PlayerSettings, hasSilo: Boolean = true, hasSubtitleServer: Boolean = hasSilo, onLiveStreams: (() -> Unit)? = null): List<SettingRow> {
        val episodes = "Episodes and films"
        val picture = "Picture and sound"
        val other = "Other apps"
        return listOfNotNull(
            SettingRow("Skip intros and recaps", if (s.autoSkipIntro) "Automatically" else "Show a button", section = episodes) {
                update { it.copy(autoSkipIntro = !it.autoSkipIntro) }
            },
            SettingRow("Play the next episode", if (s.autoPlayNext) "After a 10-second countdown" else "Ask me", section = episodes) {
                update { it.copy(autoPlayNext = !it.autoPlayNext) }
            },
            SettingRow(
                "Ask if you're still watching",
                StillWatching.label(s.stillWatchingAfter),
                detail = "When episodes have started by themselves this many times in a row with nothing pressed, the next one waits for you.",
                section = episodes,
            ) { update { it.copy(stillWatchingAfter = StillWatching.next(it.stillWatchingAfter)) } }
                .takeIf { s.autoPlayNext },
            SettingRow(
                "Cinema mode: trailers before a film",
                when (s.cinemaTrailers) {
                    0 -> "Off"
                    1 -> "1 trailer"
                    else -> "${s.cinemaTrailers} trailers"
                },
                section = episodes,
            ) { update { it.copy(cinemaTrailers = (it.cinemaTrailers + 1) % (PlayerSettings.MAX_TRAILERS + 1)) } },
            tv.halko.app.ui.live.settingsGroup("Quality", qualityRows(s), value = QualityPlan.upToLabel(s.quality)).copy(section = picture),
            SettingRow("Match the TV's refresh rate to the video", if (s.matchFrameRate) "On" else "Off", section = picture) {
                update { it.copy(matchFrameRate = !it.matchFrameRate) }
            },
            SettingRow("Dolby and DTS audio passthrough", s.audioPassthrough.label, section = picture) {
                update { it.copy(audioPassthrough = AudioPassthrough.entries[(it.audioPassthrough.ordinal + 1) % AudioPassthrough.entries.size]) }
            },
            tv.halko.app.ui.live.settingsGroup("Subtitles", subtitleRows(s, hasSilo, hasSubtitleServer), value = SubtitleStyles.label(SubtitleStyles.SIZES, s.subtitleSize))
                .copy(section = picture),
            onLiveStreams?.let {
                SettingRow("Live TV streams", "Buffer, reconnect, aspect ratio", detail = "In Settings › Live TV & guide", section = picture, onClick = it)
            },
            SettingRow("Play films and shows in", if (s.externalMedia) "Another app" else "Halko", section = other) {
                update { it.copy(externalMedia = !it.externalMedia) }
            },
            SettingRow("Play live TV in", if (s.externalLive) "Another app" else "Halko", section = other) {
                update { it.copy(externalLive = !it.externalLive) }
            },
            // Rarely changed, each with a safe default: kept out of the way, last on the page.
            tv.halko.app.ui.live.settingsGroup(
                "Advanced",
                listOf(
                    SettingRow("Convert on the server when a file can't play here", if (s.transcodeFallback) "On" else "Off") {
                        update { it.copy(transcodeFallback = !it.transcodeFallback) }
                    },
                    SettingRow("Maximum bitrate", QualityPlan.bitrateLabel(s.maxBitrateKbps)) {
                        update { it.copy(maxBitrateKbps = next(QualityPlan.BITRATES, it.maxBitrateKbps)) }
                    },
                ),
                value = "",
            ).copy(section = other),
        )
    }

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
        SettingRow(
            "When it keeps buffering",
            s.whenBuffering.label,
            detail = "Halko can lower the quality until it plays smoothly. A quality you choose in the player is only lowered if you say so.",
        ) {
            update { it.copy(whenBuffering = tv.halko.app.data.settings.WhenBuffering.entries[(it.whenBuffering.ordinal + 1) % tv.halko.app.data.settings.WhenBuffering.entries.size]) }
        },
    )

    private fun next(choices: List<Int>, current: Int): Int =
        choices[(choices.indexOf(current).coerceAtLeast(0) + 1) % choices.size]

    /** Settings › Playback › Subtitles. */
    private fun subtitleRows(s: PlayerSettings, hasSilo: Boolean, hasSubtitleServer: Boolean): List<SettingRow> = listOfNotNull(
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
        // Libass draws these as pictures, so the size, colour and edge above can't change them.
        SettingRow("Styled subtitles (ASS / SSA)", if (s.subtitleAssAsAuthored) "As the file has them" else "In your style") {
            update { it.copy(subtitleAssAsAuthored = !it.subtitleAssAsAuthored) }
        },
        // With a Silo, Jellyfin or Emby server: the profile's subtitle choices, such as "only when needed".
        SettingRow("Use your server profile's subtitle choices", if (s.subtitleChoiceFromServer) "On" else "Off") {
            update { it.copy(subtitleChoiceFromServer = !it.subtitleChoiceFromServer) }
        }.takeIf { hasSubtitleServer },
        // Only with a Silo server: its profile's style.
        SettingRow("Use your Silo profile's subtitle style", if (s.subtitleFromServer) "On" else "Off") {
            update { it.copy(subtitleFromServer = !it.subtitleFromServer) }
        }.takeIf { hasSilo },
    )
}
