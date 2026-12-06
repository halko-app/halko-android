// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import tv.halko.app.core.model.MediaItem
import tv.halko.app.data.settings.LocalPosterOverlays
import tv.halko.app.data.settings.PosterOverlays

/**
 * The colour for each band of scores, lowest first, with the score it starts at. Light shades, so a name stays
 * readable on the dark background and over a backdrop.
 */
private val BANDS = listOf(
    0f to Color(0xFFFF8585), // red
    5f to Color(0xFFFFA566), // orange
    6f to Color(0xFFFFC53D), // amber
    6.8f to Color(0xFFFFF176), // yellow
    7.5f to Color(0xFFC0EB4F), // lime
    8.5f to Color(0xFF4FE38C), // green
)

/** The best of a title's scores out of 10; null when it has none. */
fun highestScore(item: MediaItem): Float? = item.ratings.maxOfOrNull { it.outOfTen }

/** The colour of the band a score out of 10 falls in. */
fun scoreTitleColour(score: Float): Color = BANDS.last { score >= it.first || it.first == 0f }.second

/** The colour for [item]'s name, or null to leave it as it is. */
fun PosterOverlays.titleColourFor(item: MediaItem): Color? =
    if (titleColours) highestScore(item)?.let(::scoreTitleColour) else null

/** A title's name under its card, in its score's colour; [plain] without one. */
@Composable
fun TitleName(
    text: String,
    item: MediaItem,
    style: TextStyle,
    plain: Color,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
    maxLines: Int = 1,
) {
    val colour = LocalPosterOverlays.current.titleColourFor(item) ?: plain
    BasicText(
        text = text,
        style = style.copy(color = colour),
        modifier = modifier,
        minLines = minLines,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
