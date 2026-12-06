// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/** One airing or release on the calendar: an episode of a show, or a film's release. */
data class CalendarEntry(
    /** The episode or film. Opening it goes to the server's page for it. */
    val item: MediaItem,
    /** The local day it's listed under, YYYY-MM-DD. */
    val day: String,
    /** When it airs, when the server knows the time as well as the day. */
    val airAtEpochMs: Long? = null,
    val badges: Set<CalendarBadge> = emptySet(),
)

enum class CalendarBadge(val label: String) {
    SERIES_PREMIERE("Series premiere"),
    SEASON_PREMIERE("Season premiere"),
    FINALE("Finale"),
}
