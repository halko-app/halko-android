// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HalkoPalettesTest {
    /** WCAG contrast ratio between two opaque colours. */
    private fun contrast(a: Color, b: Color): Double {
        val hi = maxOf(a.luminance(), b.luminance()).toDouble()
        val lo = minOf(a.luminance(), b.luminance()).toDouble()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun idsAreUniqueAndTheFirstThemeIsTheDefault() {
        val ids = HalkoPalettes.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("ivory", ids.first())
        assertSame(HalkoPalettes.all.first(), HalkoPalettes.default)
    }

    @Test
    fun theSevenThemesComeInTheAgreedOrder() {
        assertEquals(
            listOf("ivory", "oled", "soft", "strong", "paper", "amethyst", "gilt"),
            HalkoPalettes.all.map { it.id },
        )
        assertEquals(listOf("paper"), HalkoPalettes.all.filter { it.isLight }.map { it.id })
    }

    @Test
    fun anUnknownOrMissingIdGivesTheDefault() {
        assertSame(HalkoPalettes.default, HalkoPalettes.byId(null))
        assertSame(HalkoPalettes.default, HalkoPalettes.byId(""))
        assertSame(HalkoPalettes.default, HalkoPalettes.byId("no-such-theme"))
    }

    @Test
    fun aKnownIdFindsItsTheme() {
        HalkoPalettes.all.forEach { assertSame(it, HalkoPalettes.byId(it.id)) }
    }

    @Test
    fun everyThemeIsReadable() {
        for (p in HalkoPalettes.all) {
            val name = p.id
            for (surface in listOf(p.Background, p.Surface, p.SurfaceVariant, p.SurfaceHigh)) {
                assertTrue("$name text on $surface", contrast(p.OnBackground, surface) >= 7.0)
                assertTrue("$name secondary text on $surface", contrast(p.OnSurfaceVariant, surface) >= 4.5)
            }
            assertTrue("$name text on the focus fill", contrast(p.OnFocus, p.Focus) >= 4.5)
            assertTrue("$name text on a focused row", contrast(p.OnFocusContainer, p.FocusContainer) >= 4.5)
            assertTrue("$name text on gold", contrast(p.OnPrimary, p.Primary) >= 4.5)
            assertTrue("$name text on purple", contrast(p.OnAccent, p.Accent) >= 4.5)
            assertTrue("$name text on the update badge", contrast(p.OnUpdate, p.Update) >= 4.5)
            assertTrue("$name text on a chosen item", contrast(p.OnPrimaryContainer, p.PrimaryContainer) >= 4.5)
            assertTrue("$name menu stands out from the page", contrast(p.Menu, p.Background) >= 1.12)
            assertTrue("$name open menu stands out from the page", contrast(p.MenuOpen, p.Background) >= 1.12)
            assertTrue("$name text on the open menu", contrast(p.OnBackground, p.MenuOpen) >= 7.0)
            assertTrue("$name purple on the background", contrast(p.Accent, p.Background) >= 3.0)
        }
    }

    @Test
    fun aFocusedListRowHasABarExceptInTheHighContrastTheme() {
        for (p in HalkoPalettes.all) {
            val look = p.RowFocus
            if (p.id == "strong") {
                assertTrue("strong keeps the ring", look.ring)
                assertNull("strong has no bar", look.bar)
            } else {
                assertFalse("${p.id} has no ring", look.ring)
                val bar = look.bar
                assertNotNull("${p.id} has a bar", bar)
                assertTrue("${p.id} bar on the focused fill", contrast(bar!!, look.fill) >= 3.0)
            }
            assertTrue("${p.id} focused text on its fill", contrast(look.text, look.fill) >= 4.5)
            assertTrue("${p.id} focused row differs from a chosen one", look.fill != p.PrimaryContainer)
        }
    }

    @Test
    fun aRowsIconsAreReadableInEveryStateOnlyInTheRowsOwnColour() {
        // The colours a row hands its icons: its focused text on its focused fill, its chosen text on its chosen tint, and
        // the page's ink at rest. Each must show (3 to 1 is the guide for icons).
        for (p in HalkoPalettes.all) {
            assertTrue("${p.id} icon on a focused row", contrast(p.RowFocus.text, p.RowFocus.fill) >= 3.0)
            assertTrue("${p.id} icon on a chosen row", contrast(p.OnPrimaryContainer, p.PrimaryContainer) >= 3.0)
            assertTrue("${p.id} icon on a resting row", contrast(p.OnBackground, p.Background) >= 3.0)
        }
        // Why a row must pass its colour down: the page's ink is lost on Paper's ink focus fill, where an icon left in it vanished.
        val paper = HalkoPalettes.Paper
        assertTrue(contrast(paper.OnBackground, paper.RowFocus.fill) < 3.0)
    }

    @Test
    fun theFocusedRowTakesEachThemesOwnColours() {
        // Gold text and bar on a lighter fill; Amethyst's bar is its lilac; Paper's row is ink with a brighter gold.
        assertEquals(HalkoPalettes.Ivory.Primary, HalkoPalettes.Ivory.RowFocus.text)
        assertEquals(HalkoPalettes.Ivory.Primary, HalkoPalettes.Ivory.RowFocus.bar)
        assertEquals(HalkoPalettes.Amethyst.Accent, HalkoPalettes.Amethyst.RowFocus.bar)
        assertEquals(HalkoPalettes.Amethyst.Primary, HalkoPalettes.Amethyst.RowFocus.text)
        assertEquals(HalkoPalettes.Paper.OnBackground, HalkoPalettes.Paper.RowFocus.fill)
        assertTrue(HalkoPalettes.Paper.RowFocus.text.luminance() > HalkoPalettes.Paper.Primary.luminance())
        assertEquals(Color.White, HalkoPalettes.Strong.RowFocus.fill)
        assertEquals(Color.Black, HalkoPalettes.Strong.RowFocus.text)
    }

    @Test
    fun theLogoReadsOnEveryThemesTile() {
        // The logo's pale lines, its gold ring and both ends of its gradient, on the near-black or the theme's own tile.
        val marks = listOf(0xFFF6A8FF, 0xFF7C6BFF, 0xFFF4EEFF, 0xFFF2C14E).map { Color(it) }
        for (p in HalkoPalettes.all) {
            val ground = p.LogoGround ?: Color(0xFF0B0A12)
            marks.forEach { assertTrue("${p.id} logo colour $it", contrast(it, ground) >= 3.0) }
            assertTrue("${p.id} tile bell", contrast(p.Update, ground) >= 3.0)
        }
        assertNotNull(HalkoPalettes.Paper.LogoGround)
    }
}
