// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tv.halko.app.core.model.Rating

/** A review service's short label and its own colour, for the chip beside a score on a title page. */
internal class ScoreChipLook(val label: String, val container: Color, val content: Color)

/**
 * Every service reads the same way: a short text label and the score on the service's colour, black on all of them. No logos or
 * icons, so a score is read from its number. Black keeps at least 4.5 to 1 on each colour (a test checks it).
 */
internal fun scoreChipLook(source: Rating.Source): ScoreChipLook = when (source) {
    Rating.Source.IMDB -> ScoreChipLook("IMDb", Color(0xFFF5C518), Color.Black)
    Rating.Source.RT_CRITIC -> ScoreChipLook("RT", Color(0xFFFA320A), Color.Black)
    Rating.Source.RT_AUDIENCE -> ScoreChipLook("RT Aud", Color(0xFFFA320A), Color.Black)
    Rating.Source.TMDB -> ScoreChipLook("TMDB", Color(0xFF01B4E4), Color.Black)
    Rating.Source.METACRITIC -> ScoreChipLook("MC", Color(0xFF66CC33), Color.Black)
    Rating.Source.LETTERBOXD -> ScoreChipLook("LB", Color(0xFF40BCF4), Color.Black)
    Rating.Source.TRAKT -> ScoreChipLook("Trakt", Color(0xFFED1C24), Color.Black)
}

/** The service's full name, for Settings. */
internal fun scoreServiceName(source: Rating.Source): String = when (source) {
    Rating.Source.RT_CRITIC -> "Rotten Tomatoes critics"
    Rating.Source.RT_AUDIENCE -> "Rotten Tomatoes audience"
    else -> source.label
}

/** The score as a screen reader says it: the service's full name, then the number. */
internal fun scoreDescription(rating: Rating): String = when (rating.source) {
    else -> "${scoreServiceName(rating.source)} ${rating.display}"
}

/**
 * One review score on a title page: the service's label and the number together on the service's colour, both in the
 * chip's text colour, so the number reads whatever backdrop is behind the page. The screens give the type styles, so the
 * chip looks the same on the TV and the phone.
 */
@Composable
fun ScoreChip(
    rating: Rating,
    chipStyle: TextStyle,
    scoreStyle: TextStyle,
    modifier: Modifier = Modifier,
    logos: Boolean = tv.halko.app.data.settings.LocalPosterOverlays.current.scoreChipLogos,
) {
    // With logos on, a service Halko has a logo for shows it on a dark chip, so the logo's own colours read.
    val logo = if (logos) ratingLogo(rating.source) else null
    val look = if (logo != null) ScoreChipLook("", LogoChip, Color.White) else scoreChipLook(rating.source)
    Row(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = scoreDescription(rating) }
            .background(look.container, RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo != null) {
            val height = with(androidx.compose.ui.platform.LocalDensity.current) { scoreStyle.fontSize.toDp() }
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(logo),
                contentDescription = null,
                modifier = Modifier.height(height),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
        } else {
            BasicText(
                look.label,
                style = chipStyle.copy(color = look.content, fontWeight = FontWeight.Black),
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.width(5.dp))
        BasicText(
            rating.display,
            style = scoreStyle.copy(color = look.content, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

/** The chip behind a service's logo: dark, so every logo's own colours read on it. */
private val LogoChip = Color(0xFF1B1B1F)

/** A chip at a settings row's size, so the row shows how the score will look. */
@Composable
fun ScoreChipSample(rating: Rating) {
    val style = TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp))
    ScoreChip(rating, style, style)
}
