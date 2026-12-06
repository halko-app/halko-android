// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaItem

/** Keeps a library screen's calendar to the titles it holds (a Sport section shows only sport). */
object CalendarScope {
    /**
     * Entries whose show (or film) is among [titles]: by the server's reference, or by name, which also catches the
     * same show's entries from another server and servers that don't say which show an episode belongs to.
     */
    fun within(entries: List<CalendarEntry>, titles: List<MediaItem>): List<CalendarEntry> {
        val refs = titles.mapTo(HashSet()) { it.ref }
        val names = titles.mapTo(HashSet()) { it.title.trim().lowercase() }
        return entries.filter { e ->
            val item = e.item
            item.ref in refs || item.showRef in refs || (item.showTitle ?: item.title).trim().lowercase() in names
        }
    }
}
