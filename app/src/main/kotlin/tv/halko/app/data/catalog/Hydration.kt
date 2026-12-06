// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef

/**
 * Whole-catalogue reads leave out each title's overview and backdrop. The few that reach a row on screen get them
 * back here.
 */
object Hydration {
    data class Details(val overview: String?, val backdrop: String?)

    fun fill(items: List<MediaItem>, details: Map<MediaRef, Details>): List<MediaItem> = items.map { item ->
        val d = details[item.ref] ?: return@map item
        item.copy(overview = item.overview ?: d.overview, artwork = item.artwork.copy(backdrop = item.artwork.backdrop ?: d.backdrop))
    }
}
