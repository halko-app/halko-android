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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import tv.halko.app.ui.theme.HalkoColors

/** What is waiting: something that needs the viewer, new notifications, an update. */
data class LogoMarks(
    val attention: Boolean = false,
    val notices: Boolean = false,
    val update: Boolean = false,
) {
    val any: Boolean get() = attention || notices || update
}

/**
 * One bell on the logo tile's top-right corner in this box when anything is waiting ([LogoMarks.any]), whatever it is:
 * the logo's menu (Settings on a phone) lists each kind on its own row. [size] across, standing out from the tile's
 * corner by [outset], edged in the tile's own colour so it reads on every theme's page.
 */
@Composable
fun BoxScope.LogoBadges(marks: LogoMarks, size: Dp, outset: Dp) {
    if (!marks.any) return
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset(outset, -outset)
            .size(size)
            .background(HalkoColors.LogoGround, CircleShape)
            .padding(size * 0.1f)
            .background(HalkoColors.Update, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(Icons.Rounded.Notifications, contentDescription = null, colorFilter = ColorFilter.tint(HalkoColors.LogoGround), modifier = Modifier.size(size * 0.62f))
    }
}
