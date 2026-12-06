// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaItem
import tv.halko.app.provider.LibraryChange

/**
 * How the catalogue keeps up with the servers between full reads. Servers that report changes over a live connection
 * (Jellyfin, Emby, Plex) are listened to; the rest are asked for their newest titles when Halko comes back on screen,
 * every [CHECK_MS] while it's open, and in the background job. Removals and changed details wait for the next full
 * read, unless the server reports a removal.
 */
object CatalogFreshness {
    const val CHECK_MS = 15 * 60 * 1000L
    private const val FIRST_RETRY_MS = 30_000L
    private const val LONGEST_RETRY_MS = 10 * 60 * 1000L

    sealed interface NewTitles {
        data object None : NewTitles
        data class Add(val items: List<MediaItem>) : NewTitles
        /** Every title on a full page is new, so there may be more beyond it. */
        data object Reread : NewTitles
    }

    /** What to do with a library's [newest] page (sorted by date added) given the ids already [known]. */
    fun newTitles(newest: List<MediaItem>, known: Set<String>, pageFull: Boolean): NewTitles {
        val unknown = newest.filter { it.ref.itemId !in known }
        return when {
            unknown.isEmpty() -> NewTitles.None
            pageFull && unknown.size == newest.size -> NewTitles.Reread
            else -> NewTitles.Add(unknown)
        }
    }

    enum class Action { CHECK, REREAD }

    fun action(change: LibraryChange): Action = when (change) {
        LibraryChange.ADDED -> Action.CHECK
        LibraryChange.REMOVED -> Action.REREAD
    }

    /** How long to wait before reconnecting after the [attempt]th drop in a row (0 is the first). */
    fun reconnectDelay(attempt: Int): Long =
        (FIRST_RETRY_MS shl attempt.coerceIn(0, 10)).coerceAtMost(LONGEST_RETRY_MS)

    fun checkDue(lastCheck: Long?, now: Long): Boolean = lastCheck == null || now - lastCheck >= CHECK_MS
}
