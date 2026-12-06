// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.series

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.provider.MediaSource

/** The same episode of a show on another server, by its season and episode numbers. */
object EpisodeFinder {
    /** Episode [episode] of season [season] of [show] on [source]; null when that server hasn't got it. Throws when it can't be asked. */
    suspend fun find(source: MediaSource, show: MediaRef, season: Int, episode: Int): MediaItem? {
        val seasonItem = source.children(show).firstOrNull { it.seasonNumber == season } ?: return null
        return source.children(seasonItem.ref).firstOrNull { it.episodeNumber == episode && (it.seasonNumber == null || it.seasonNumber == season) }
    }
}
