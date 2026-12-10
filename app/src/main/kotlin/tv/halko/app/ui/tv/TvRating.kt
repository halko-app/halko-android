// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton
import tv.halko.app.ui.theme.onWheel

/** A 1–10 rating as stars: "3½ stars". */
fun starsLabel(rating: Int): String {
    val whole = rating / 2
    val half = rating % 2 == 1
    val count = (if (whole > 0) whole.toString() else "") + if (half) "½" else ""
    return if (rating <= 2) "$count star" else "$count stars"
}

/** The rating (1–10) at [x] across stars [width] wide: the left half of a star is its half. */
internal fun ratingAt(x: Float, width: Float): Int =
    if (width <= 0f) 1 else (x / width * 10).toInt().plus(1).coerceIn(1, 10)

/** Five stars filled to [rating] (1–10, halves allowed). */
@Composable
fun RatingStars(rating: Int, size: androidx.compose.ui.unit.Dp = 32.dp, tint: Color = HalkoColors.Primary) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (star in 1..5) {
            val icon = when {
                rating >= star * 2 -> Icons.Rounded.Star
                rating == star * 2 - 1 -> Icons.AutoMirrored.Rounded.StarHalf
                else -> Icons.Rounded.StarBorder
            }
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
        }
    }
}

/**
 * Rate a title: Left / Right move half a star, Save keeps it, Remove clears an existing rating. Opened by a
 * button click (on key release), so no stray OK reaches it.
 */
@Composable
fun TvRatingDialog(current: Int?, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableIntStateOf(current ?: 6) }
    val stars = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(min = 360.dp, max = 460.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Your rating", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    Modifier
                        .focusRequester(stars)
                        .focusable(interactionSource = interaction)
                        .onWheel { by ->
                            if (by.y != 0f) value = (value + if (by.y < 0) 1 else -1).coerceIn(1, 10)
                            true
                        }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionLeft -> { value = (value - 1).coerceAtLeast(1); true }
                                Key.DirectionRight -> { value = (value + 1).coerceAtMost(10); true }
                                else -> false
                            }
                        }
                        .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(10.dp)) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .pointerInput(Unit) { detectTapGestures { value = ratingAt(it.x, size.width.toFloat()) } },
                ) {
                    RatingStars(value, size = 40.dp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    starsLabel(value) + "  ·  Left / Right to change",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = { onSave(value) }) { Text("Save") }
                    if (current != null) TvOutlinedButton(onClick = { onSave(null) }) { Text("Remove rating") }
                    TvOutlinedButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { stars.requestFocus() } }
}
