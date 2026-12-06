// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.Serializable
import tv.halko.app.provider.SubtitleAppearance

/** `GET /api/v2/settings/subtitle-appearance/effective`: the device override when there is one, else the profile's. */
@Serializable
internal data class EffectiveSubtitleAppearance(val effectiveValue: String = "")

/**
 * Silo's subtitle-appearance document (settings contract v1). Every field is optional; missing ones take Silo's
 * defaults, so these field names are camelCase, as Silo stores them.
 */
@Serializable
internal data class SiloAppearance(
    val fontSize: String = "large",
    val fontFamily: String = "sans-serif",
    val fontColor: String = "#ffffff",
    val textOpacity: Int = 100,
    val backgroundColor: String = "#000000",
    val backgroundStyle: String = "box",
    val backgroundOpacity: Int = 75,
    val textOutline: Boolean = false,
    val textOutlineColor: String = "#000000",
    val position: String = "bottom",
) {
    fun toAppearance(): SubtitleAppearance {
        val box = backgroundStyle == "box"
        return SubtitleAppearance(
            textSize = when (fontSize) {
                "small" -> 0.045f
                "medium" -> 0.05f
                "xlarge" -> 0.065f
                "xxlarge" -> 0.08f
                else -> 0.0533f
            },
            fontFamily = fontFamily.takeUnless { it == "sans-serif" || it.isBlank() },
            textColour = colour(fontColor, textOpacity, 0xFFFFFF),
            backgroundColour = if (box) colour(backgroundColor, backgroundOpacity, 0) else 0,
            edge = when {
                backgroundStyle == "shadow" -> SubtitleAppearance.Edge.DROP_SHADOW
                backgroundStyle == "outline" || textOutline -> SubtitleAppearance.Edge.OUTLINE
                else -> SubtitleAppearance.Edge.NONE
            },
            edgeColour = colour(textOutlineColor, 100, 0),
            position = when (position) {
                "top" -> SubtitleAppearance.Position.TOP
                "lower-third" -> SubtitleAppearance.Position.LOWER_THIRD
                else -> SubtitleAppearance.Position.BOTTOM
            },
        )
    }

    companion object {
        private val Lenient = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** Null when nothing is set, so Halko's own style applies. */
        fun parse(value: String): SiloAppearance? =
            value.takeIf { it.isNotBlank() }?.let { runCatching { Lenient.decodeFromString(serializer(), it) }.getOrNull() }

        /** "#rrggbb" and an opacity of 0–100 as ARGB. */
        fun colour(hex: String, opacity: Int, fallback: Int): Int {
            val rgb = hex.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: fallback
            val alpha = (opacity.coerceIn(0, 100) * 255 + 50) / 100
            return (alpha shl 24) or (rgb and 0xFFFFFF)
        }
    }
}
