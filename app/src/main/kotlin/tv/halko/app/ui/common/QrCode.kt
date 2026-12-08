// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Light modules around the code, as the standard asks, so a camera finds its edges on any background. */
private const val QUIET_ZONE = 4

/**
 * A QR code for [text], always black on white whatever the theme, with its quiet zone drawn in. Sized for reading
 * from across a room by default. Draws nothing if the text is too long to encode.
 */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier, size: Dp = 200.dp) {
    val qr = remember(text) { runCatching { QrEncoder.encode(text) }.getOrNull() } ?: return
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cells = qr.size + 2 * QUIET_ZONE
        // Whole pixels per module, centred, so edges stay sharp; a fraction only when the space is very small.
        val module = (this.size.minDimension / cells).let { if (it >= 2f) kotlin.math.floor(it) else it }
        val start = (this.size.minDimension - module * cells) / 2 + module * QUIET_ZONE
        val cell = Size(module, module)
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (qr[x, y]) drawRect(Color.Black, Offset(start + x * module, start + y * module), cell)
        }
    }
}
