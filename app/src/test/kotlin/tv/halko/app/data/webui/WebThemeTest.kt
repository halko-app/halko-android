// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.ui.theme.HalkoPalettes

class WebThemeTest {
    @Test
    fun `every theme gives the same variables, and an unknown id gives the default`() {
        val keys = WebTheme.variables(HalkoPalettes.default).keys
        HalkoPalettes.all.forEach { assertEquals(it.id, keys, WebTheme.variables(it).keys) }
        assertEquals("ivory", WebTheme.json("no-such-theme")["id"].toString().trim('"'))
        assertEquals("ivory", WebTheme.json(null)["id"].toString().trim('"'))
    }

    @Test
    fun `colours are plain hex or rgba that a stylesheet reads`() {
        val hex = Regex("#[0-9a-f]{6}")
        val rgba = Regex("rgba\\(\\d+, \\d+, \\d+, [0-9.]+\\)")
        HalkoPalettes.all.forEach { p ->
            WebTheme.variables(p).forEach { (k, v) -> assertTrue("${p.id} $k = $v", hex.matches(v) || rgba.matches(v)) }
        }
    }

    @Test
    fun `the page's light flag follows the theme`() {
        assertEquals("true", WebTheme.json("paper")["light"].toString())
        assertEquals("false", WebTheme.json("ivory")["light"].toString())
    }

    @Test
    fun `text on the purple button reads on every theme`() {
        // The page's button is a gradient from the accent to a darker accent (--accent-2): the text must read on both ends.
        HalkoPalettes.all.forEach { p ->
            val on = p.OnAccent
            val darker = Color(p.Accent.red * 0.78f, p.Accent.green * 0.78f, p.Accent.blue * 0.78f)
            listOf("accent" to p.Accent, "accent-2" to darker).forEach { (end, fill) ->
                val ratio = (maxOf(on.luminance(), fill.luminance()) + 0.05f) / (minOf(on.luminance(), fill.luminance()) + 0.05f)
                assertTrue("${p.id} $end $ratio", ratio >= 4.5f)
            }
        }
    }
}
