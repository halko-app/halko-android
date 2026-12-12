// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Page

/** Reads a whole server library a page at a time, handing titles on in batches so no library is ever held whole. */
object CatalogPages {
    private const val BATCH = 600
    /** Over a million titles: only there so a server that never ends can't be read for ever. */
    private const val MAX_PAGES = 20_000

    suspend fun read(
        fetch: suspend (cursor: String?) -> Page<MediaItem>,
        batch: Int = BATCH,
        write: suspend (List<MediaItem>) -> Unit,
    ) {
        var held = ArrayList<MediaItem>()
        var cursor: String? = null
        val seen = HashSet<String>()
        var pages = 0
        do {
            val page = fetch(cursor)
            held.addAll(page.items)
            if (held.size >= batch) {
                write(held)
                held = ArrayList()
            }
            cursor = page.nextCursor
            pages++
            if (cursor == null) break
            check(seen.add(cursor)) { "Repeated library cursor" }
            check(pages < MAX_PAGES) { "Too many library pages" }
        } while (true)
        if (held.isNotEmpty()) write(held)
    }
}
