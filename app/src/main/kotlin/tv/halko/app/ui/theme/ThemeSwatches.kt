// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * A theme's five colours side by side (background, surface, text, purple, gold), drawn from the palette itself so the
 * picker never shows a colour the theme does not have. A thin outline keeps the dark ones visible on a dark page.
 */
@Composable
fun ThemeSwatches(palette: HalkoPalette, modifier: Modifier = Modifier) {
    val colours = listOf(palette.Background, palette.Surface, palette.OnBackground, palette.Accent, palette.Primary)
    Row(modifier.border(1.dp, HalkoColors.Border, RoundedCornerShape(6.dp)).padding(1.dp)) {
        colours.forEach { c -> Spacer(Modifier.width(12.dp).height(22.dp).background(c)) }
    }
}

/**
 * A small picture of Home in a theme, drawn from the palette: the side rail, the featured title with its Play button,
 * and a row of posters with the first one focused. It is a sketch, not a screenshot, so it never goes out of date
 * with the art; it only shows what the colours do.
 */
@Composable
fun ThemeMiniature(palette: HalkoPalette, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).border(1.dp, HalkoColors.Border, RoundedCornerShape(8.dp)),
    ) {
        val w = size.width
        val h = size.height
        fun rect(x: Float, y: Float, rw: Float, rh: Float, c: androidx.compose.ui.graphics.Color, r: Float = 0.012f) =
            drawRoundRect(c, androidx.compose.ui.geometry.Offset(x * w, y * h), androidx.compose.ui.geometry.Size(rw * w, rh * h), androidx.compose.ui.geometry.CornerRadius(r * w))
        drawRect(palette.Background)
        // The side rail, with Home chosen in purple.
        rect(0f, 0f, 0.09f, 1f, palette.Surface, 0f)
        for (i in 0 until 5) {
            val c = if (i == 0) palette.Accent else palette.OnSurfaceVariant.copy(alpha = 0.55f)
            drawCircle(c, w * 0.012f, androidx.compose.ui.geometry.Offset(w * 0.045f, h * (0.16f + i * 0.11f)))
        }
        // The featured title: a heading, two lines of text, Play (the focus fill) and a quiet second button.
        rect(0.14f, 0.12f, 0.36f, 0.075f, palette.OnBackground)
        rect(0.14f, 0.24f, 0.5f, 0.03f, palette.OnSurfaceVariant)
        rect(0.14f, 0.30f, 0.42f, 0.03f, palette.OnSurfaceVariant.copy(alpha = 0.7f))
        rect(0.14f, 0.38f, 0.14f, 0.09f, palette.Focus, 0.02f)
        rect(0.14f + 0.03f, 0.38f + 0.035f, 0.08f, 0.02f, palette.OnFocus)
        rect(0.30f, 0.38f, 0.13f, 0.09f, palette.SurfaceVariant, 0.02f)
        // A row of posters, the first one focused, with a gold progress bar and badge.
        val pw = 0.15f
        for (i in 0 until 4) {
            val x = 0.14f + i * (pw + 0.025f)
            rect(x, 0.58f, pw, 0.34f, if (i % 2 == 0) palette.SurfaceHigh else palette.SurfaceVariant)
        }
        val ring = palette.FocusRing.value / 960f * w * 2.5f
        drawRoundRect(
            palette.Focus,
            androidx.compose.ui.geometry.Offset(0.14f * w, 0.58f * h),
            androidx.compose.ui.geometry.Size(pw * w, 0.34f * h),
            androidx.compose.ui.geometry.CornerRadius(0.012f * w),
            style = androidx.compose.ui.graphics.drawscope.Stroke(ring.coerceAtLeast(1.5f)),
        )
        rect(0.14f + 0.012f, 0.58f + 0.30f, pw * 0.6f, 0.012f, palette.Primary, 0.004f)
        rect(0.14f + pw - 0.05f, 0.58f + 0.015f, 0.04f, 0.03f, palette.Primary, 0.006f)
        drawCircle(palette.Accent, w * 0.01f, androidx.compose.ui.geometry.Offset(0.14f * w + (pw + 0.025f) * 2 * w + pw * w - w * 0.02f, 0.58f * h + h * 0.03f))
    }
}
