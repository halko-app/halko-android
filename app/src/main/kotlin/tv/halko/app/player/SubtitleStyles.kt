// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.graphics.Color
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import tv.halko.app.data.settings.PlayerSettings

/** The user's subtitle look (Settings › Playback), applied to every player. */
@UnstableApi
object SubtitleStyles {
    /** Text height as a fraction of the video height; Media3's default is 0.0533. */
    val SIZES = listOf("Small" to 0.045f, "Normal" to 0.0533f, "Large" to 0.065f, "Extra large" to 0.08f)
    val COLOURS = listOf("White" to Color.WHITE, "Yellow" to 0xFFFFE14D.toInt(), "Cyan" to 0xFF7FE7FF.toInt())
    val BACKGROUNDS = listOf("None" to Color.TRANSPARENT, "Translucent" to 0x99000000.toInt(), "Black" to Color.BLACK)
    val EDGES = listOf(
        "Outline" to CaptionStyleCompat.EDGE_TYPE_OUTLINE,
        "Drop shadow" to CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
        "None" to CaptionStyleCompat.EDGE_TYPE_NONE,
    )

    fun style(s: PlayerSettings): CaptionStyleCompat = CaptionStyleCompat(
        COLOURS.pick(s.subtitleColour),
        BACKGROUNDS.pick(s.subtitleBackground),
        Color.TRANSPARENT,
        EDGES.pick(s.subtitleEdge),
        Color.BLACK,
        null,
    )

    fun textSize(s: PlayerSettings): Float = SIZES.pick(s.subtitleSize)

    fun apply(view: SubtitleView?, s: PlayerSettings) {
        view ?: return
        view.setStyle(style(s))
        view.setFractionalTextSize(textSize(s))
        view.setApplyEmbeddedStyles(s.subtitleFileStyles)
        view.setApplyEmbeddedFontSizes(s.subtitleFileStyles)
    }

    /** The server profile's style ([SubtitleAppearance]) in place of Halko's own; the file-styles switch still applies. */
    fun apply(view: SubtitleView?, s: PlayerSettings, server: tv.halko.app.provider.SubtitleAppearance?) {
        view ?: return
        if (server == null || !s.subtitleFromServer) {
            apply(view, s)
            view.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
            return
        }
        view.setStyle(
            CaptionStyleCompat(
                server.textColour,
                server.backgroundColour,
                Color.TRANSPARENT,
                when (server.edge) {
                    tv.halko.app.provider.SubtitleAppearance.Edge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
                    tv.halko.app.provider.SubtitleAppearance.Edge.DROP_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                    tv.halko.app.provider.SubtitleAppearance.Edge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
                },
                server.edgeColour,
                server.fontFamily?.let { android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL) },
            ),
        )
        view.setFractionalTextSize(server.textSize)
        view.setApplyEmbeddedStyles(s.subtitleFileStyles)
        view.setApplyEmbeddedFontSizes(s.subtitleFileStyles)
        // Media3 has no top placement for plain cues; raising the bottom padding moves them up the picture.
        view.setBottomPaddingFraction(
            when (server.position) {
                tv.halko.app.provider.SubtitleAppearance.Position.BOTTOM -> SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
                tv.halko.app.provider.SubtitleAppearance.Position.LOWER_THIRD -> 0.22f
                tv.halko.app.provider.SubtitleAppearance.Position.TOP -> 0.78f
            },
        )
    }

    fun label(options: List<Pair<String, *>>, index: Int): String = options[index.coerceIn(0, options.lastIndex)].first

    private fun <T> List<Pair<String, T>>.pick(index: Int): T = this[index.coerceIn(0, lastIndex)].second
}
