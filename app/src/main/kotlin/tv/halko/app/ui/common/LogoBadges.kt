// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Upgrade
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import tv.halko.app.ui.theme.HalkoColors

/**
 * What the logo's corners say, each in its own place with its own icon, so they can be told apart at a glance: something
 * that needs the viewer (top left), new notifications (top right) and an update waiting (bottom left). The bottom right
 * is the active profile's picture.
 */
data class LogoMarks(
    val attention: Boolean = false,
    val notices: Boolean = false,
    val update: Boolean = false,
) {
    val any: Boolean get() = attention || notices || update
}

/**
 * The corner badges over a logo tile in this box: [size] across, standing out from the tile's corners by [outset]. Each
 * is edged in the tile's near-black, so it reads on every theme's page.
 */
@Composable
fun BoxScope.LogoBadges(marks: LogoMarks, size: Dp, outset: Dp) {
    if (marks.attention) {
        Badge(Icons.Rounded.PriorityHigh, HalkoColors.Error, Color.White, size, Modifier.align(Alignment.TopStart).offset(-outset, -outset))
    }
    if (marks.notices) {
        // White, not the theme's accent: some themes' accent is gold, which would make it look like the update.
        Badge(Icons.Rounded.Notifications, Color.White, HalkoColors.LogoTile, size, Modifier.align(Alignment.TopEnd).offset(outset, -outset))
    }
    if (marks.update) {
        // Gold is kept for the update, as on the menu's Install update row.
        Badge(Icons.Rounded.Upgrade, HalkoColors.Update, HalkoColors.LogoTile, size, Modifier.align(Alignment.BottomStart).offset(-outset, outset))
    }
}

@Composable
private fun Badge(icon: ImageVector, fill: Color, ink: Color, size: Dp, modifier: Modifier) {
    Box(
        modifier
            .size(size)
            .background(HalkoColors.LogoTile, CircleShape)
            .padding(size * 0.1f)
            .background(fill, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(ink), modifier = Modifier.size(size * 0.62f))
    }
}
