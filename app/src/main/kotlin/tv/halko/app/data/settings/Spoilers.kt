// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType

/**
 * Hiding spoilers: an episode the viewer hasn't started shows the show's picture in place of its own still, and no
 * synopsis. Once it is started or watched, everything shows.
 */
object Spoilers {
    const val HIDDEN_SYNOPSIS = "Synopsis hidden until you watch it."

    fun hides(item: MediaItem, on: Boolean): Boolean =
        on && item.type == MediaType.EPISODE && !item.watchState.watched && item.watchState.positionMs <= 0

    /** The picture to draw for an episode card: its still, or (hidden) the show's backdrop or poster. */
    fun picture(item: MediaItem, on: Boolean): String? =
        if (hides(item, on)) item.artwork.backdrop ?: item.artwork.poster else item.artwork.thumb ?: item.artwork.backdrop

    /** The synopsis to show, or null when there is none or it is hidden. */
    fun synopsis(item: MediaItem, on: Boolean): String? =
        item.overview?.takeIf { it.isNotBlank() && !hides(item, on) }
}
