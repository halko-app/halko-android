// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.catalog.CatalogStore
import tv.halko.app.data.catalog.TitleKey

/** Keeps a library screen's calendar to the titles it holds (a Sport section shows only sport). */
object CalendarScope {
    /** What to ask the libraries about for [entries]: each entry's own and its show's references, and its show's name. */
    fun asked(entries: List<CalendarEntry>): Pair<Set<MediaRef>, Set<String>> =
        entries.flatMapTo(HashSet()) { listOfNotNull(it.item.ref, it.item.showRef) } to
            entries.mapTo(HashSet()) { TitleKey.of(nameOf(it)) }

    /**
     * Entries whose show (or film) the libraries [held]: by the server's reference, or by name, which also catches the
     * same show's entries from another server and servers that don't say which show an episode belongs to.
     */
    fun within(entries: List<CalendarEntry>, held: CatalogStore.Held): List<CalendarEntry> =
        entries.filter { e -> e.item.ref in held.refs || e.item.showRef in held.refs || TitleKey.of(nameOf(e)) in held.names }

    private fun nameOf(e: CalendarEntry) = e.item.showTitle ?: e.item.title
}
