// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType

/** The second line of the system's "now playing" card: "Show · S2 E5" for an episode, nothing for a film. */
internal fun nowPlayingSubtitle(item: MediaItem): String? {
    if (item.type != MediaType.EPISODE) return null
    val number = listOfNotNull(item.seasonNumber?.let { "S$it" }, item.episodeNumber?.let { "E$it" }).joinToString(" ")
    return listOfNotNull(item.showTitle?.takeIf { it.isNotBlank() }, number.takeIf { it.isNotEmpty() })
        .joinToString(" · ").ifEmpty { null }
}
