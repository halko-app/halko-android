// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import tv.halko.app.core.model.MediaItem

/**
 * What a screen reader says for a poster card: the name, then what the picture shows only by its badges. "Trinity, 2026,
 * rated TV-14, 40 percent watched". A card that only said the name left out whether a film was watched or half seen.
 */
fun MediaItem.cardLabel(country: String? = null): String {
    val parts = mutableListOf<String>()
    val name = showTitle ?: title
    parts += name
    if (seasonNumber != null && episodeNumber != null) {
        parts += "season $seasonNumber, episode $episodeNumber"
        if (showTitle != null && title.isNotBlank() && title != showTitle) parts += title
    } else {
        year?.let { y -> if (!name.contains(y.toString())) parts += y.toString() }
    }
    displayRating(contentRating, country)?.let { parts += "rated $it" }
    val progress = watchState.progress
    when {
        watchState.watched -> parts += "watched"
        progress != null && progress > 0f && progress < 1f -> parts += "${(progress * 100).toInt().coerceIn(1, 99)} percent watched"
        (unwatchedCount ?: 0) > 0 -> parts += if (unwatchedCount == 1) "1 unwatched episode" else "$unwatchedCount unwatched episodes"
    }
    return parts.joinToString(", ")
}
