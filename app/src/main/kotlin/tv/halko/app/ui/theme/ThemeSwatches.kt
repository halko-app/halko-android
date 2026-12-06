// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
