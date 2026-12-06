// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tv.halko.app.ui.theme.HalkoPalette
import tv.halko.app.ui.theme.HalkoPalettes

/** The set-up page's colours for a theme, as the CSS variables its stylesheet reads. */
object WebTheme {
    fun json(themeId: String?): JsonObject {
        val p = HalkoPalettes.byId(themeId)
        return buildJsonObject {
            put("id", p.id)
            put("light", p.isLight)
            put("vars", buildJsonObject { variables(p).forEach { (k, v) -> put(k, v) } })
        }
    }

    internal fun variables(p: HalkoPalette): Map<String, String> = linkedMapOf(
        "--bg" to hex(p.Background),
        "--bg-2" to hex(p.Surface),
        "--glass" to rgba(p.Surface, 0.72f),
        "--glass-edge" to rgba(p.OnBackground, if (p.isLight) 0.14f else 0.12f),
        "--text" to hex(p.OnBackground),
        "--muted" to hex(p.OnSurfaceVariant),
        "--accent" to hex(p.Accent),
        "--accent-2" to hex(darker(p.Accent)),
        "--on-accent" to hex(onAccent(p)),
        "--live" to hex(p.Primary),
        "--ok" to hex(p.Tick),
        "--danger" to hex(p.Error),
        "--field" to rgba(p.Background, if (p.isLight) 0.9f else 0.7f),
    )

    /** Text on a purple button: white or the theme's dark ink, whichever reads better on this theme's purple. */
    internal fun onAccent(p: HalkoPalette): Color {
        val dark = p.OnPrimary
        val white = Color.White
        fun ratio(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)
        return if (ratio(dark, p.Accent) >= ratio(white, p.Accent)) dark else white
    }

    private fun darker(c: Color) = Color(c.red * 0.78f, c.green * 0.78f, c.blue * 0.78f)

    private fun hex(c: Color) = "#%06x".format(c.toArgb() and 0xFFFFFF)

    private fun rgba(c: Color, alpha: Float): String {
        val argb = c.toArgb()
        return "rgba(${(argb shr 16) and 0xFF}, ${(argb shr 8) and 0xFF}, ${argb and 0xFF}, $alpha)"
    }
}
