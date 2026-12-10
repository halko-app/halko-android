// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import tv.halko.app.core.model.AgeRating
import tv.halko.app.core.model.RatingBoard
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.Radius

/** How much an age rating's badge stands out. */
enum class AgeRatingLook {
    /** A solid chip, for a title's own page. */
    SOLID,

    /** A faint tint no taller than its line of text, for the line under a poster, where there are many at once. */
    QUIET,
}

/** The badge as a screen reader says it. It names no country: a bare "18" belongs to several, and Halko's reading is a guess. */
internal fun ageRatingDescription(rating: AgeRating): String = "Rated ${rating.label}"

/** Whether a poster's line has room for its rating beside its caption. The caption (a year or an air date) comes first. */
internal fun ratingFits(captionWidth: Int, badgeWidth: Int, gap: Int, width: Int): Boolean =
    if (captionWidth == 0) true else captionWidth + gap + badgeWidth <= width

/** Ratings from the boards Halko knows are filled in; any other is outlined, so it reads as the server's own text. */
internal fun ageRatingFilled(rating: AgeRating): Boolean = rating.board != RatingBoard.OTHER

/**
 * An age rating as a badge: one shape for every board, with the rating set the way its board writes it. Drawn in the
 * theme's own colours; no board's artwork is used. [style] and [color] are those of the text it sits beside.
 */
@Composable
fun AgeRatingBadge(
    rating: AgeRating,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    look: AgeRatingLook = AgeRatingLook.SOLID,
) {
    val shape = RoundedCornerShape(Radius.small)
    val filled = ageRatingFilled(rating)
    val quiet = look == AgeRatingLook.QUIET
    val ground = when {
        !filled -> Modifier.border(1.dp, color.copy(alpha = 0.55f), shape)
        quiet -> Modifier.background(color.copy(alpha = 0.16f), shape)
        else -> Modifier.background(color, shape)
    }
    BasicText(
        rating.label,
        style = style.copy(
            color = if (filled && !quiet) HalkoColors.Background else color,
            fontWeight = if (quiet) FontWeight.SemiBold else FontWeight.Bold,
            // Smaller letters on the same line height: the tint fills the line without making it taller.
            fontSize = if (quiet) style.fontSize * 0.9f else style.fontSize,
            letterSpacing = 0.02.em,
        ),
        // Most are a few letters, but a server may send a sentence: it wraps on a title page and is cut short in a list.
        maxLines = if (quiet) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .semantics { contentDescription = ageRatingDescription(rating) }
            .then(ground)
            .padding(horizontal = if (quiet) 5.dp else 7.dp, vertical = if (quiet) 0.dp else 2.dp),
    )
}
