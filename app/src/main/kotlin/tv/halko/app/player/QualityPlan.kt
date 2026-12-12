// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.provider.PlaybackRequest

/** Turns Settings › Playback › Quality into what a playback request asks the server for. */
object QualityPlan {

    /** The picture heights a viewer can choose, tallest first; 0 is Auto. */
    val HEIGHTS: List<Int> = listOf(0, 2160, 1080, 720, 480)

    /** The bitrate limits offered, in kilobits per second; 0 is no limit. */
    val BITRATES: List<Int> = listOf(0, 40_000, 20_000, 12_000, 8_000, 4_000, 2_000)

    /**
     * The tallest picture allowed: the chosen quality, held to 1080 lines when 4K is off. Null when nothing limits it
     * (Auto with 4K on). Auto has no height of its own until a speed reading exists (a later step).
     */
    fun maxHeight(settings: PlayerSettings): Int? {
        val chosen = settings.quality.takeIf { it > 0 }
        return when {
            !settings.allow4k -> minOf(chosen ?: FOUR_K_OFF_HEIGHT, FOUR_K_OFF_HEIGHT)
            else -> chosen
        }
    }

    /**
     * [request] with the standing choices applied. What the viewer picked for this one play (a bitrate already on the
     * request) wins over the standing limit.
     */
    fun apply(request: PlaybackRequest, settings: PlayerSettings): PlaybackRequest = request.copy(
        maxBitrateKbps = request.maxBitrateKbps ?: settings.maxBitrateKbps.takeIf { it > 0 },
        maxHeight = request.maxHeight ?: maxHeight(settings),
        allowDirectPlay = request.allowDirectPlay && settings.directPlay,
        allowTranscode = request.allowTranscode && settings.transcodeFallback,
    )

    fun heightLabel(height: Int): String = when (height) {
        0 -> "Auto"
        2160 -> "4K"
        else -> "${height}p"
    }

    /** What the setting means: a ceiling, so "Up to 1080p"; Auto has none. */
    fun upToLabel(height: Int): String = if (height <= 0) heightLabel(height) else "Up to ${heightLabel(height)}"

    fun bitrateLabel(kbps: Int): String = if (kbps <= 0) "No limit" else "${kbps / 1000} Mbps"

    private const val FOUR_K_OFF_HEIGHT = 1080
}

/**
 * The request sent to the server: the viewer's quality settings first, then what this box's audio output takes. The
 * output only avoids a codec when the server may convert it, so it must see the conversion setting already applied.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun outputRequest(request: PlaybackRequest, settings: PlayerSettings, mode: AudioPassthrough, supports: (Int) -> Boolean): PlaybackRequest =
    AudioOutput.forOutput(QualityPlan.apply(request, settings), mode, supports)
