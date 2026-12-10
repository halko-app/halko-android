// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import tv.halko.app.core.model.AgeRating
import tv.halko.app.core.model.AgeRatings

/** The viewer's country (Settings › Country), so a bare "PG" or "M" is read as that country's board. */
val LocalCountry = staticCompositionLocalOf<String?> { null }

/**
 * An age rating as it should be shown: "MA 15+" for "au/MA15+", and nothing at all for "Not Rated", "NR" or a blank, so a
 * poster doesn't carry a badge that says there is no rating. Every place that shows a rating uses this, so they agree.
 */
fun displayRating(raw: String?, country: String? = null): String? = readRating(raw, country)?.label

/** The same rating with the board it belongs to, for [AgeRatingBadge]. */
fun readRating(raw: String?, country: String? = null): AgeRating? = AgeRatings.read(raw, country)
