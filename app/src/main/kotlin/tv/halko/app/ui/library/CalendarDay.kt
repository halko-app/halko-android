// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry

/** One row of the Calendar section: a day ahead, or everything recently aired. */
data class CalendarDay(val id: String, val title: String, val entries: List<CalendarEntry>) {
    companion object {
        const val PAST_DAYS = 7L
        const val AHEAD_DAYS = 23L

        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())
        private val TIME = DateTimeFormatter.ofPattern("H:mm", Locale.getDefault())

        /** Today and the days ahead in order, then one "Recently aired" row, newest first. */
        fun group(entries: List<CalendarEntry>, today: LocalDate): List<CalendarDay> {
            val byDay = entries.groupBy { runCatching { LocalDate.parse(it.day) }.getOrNull() }
            val ahead = byDay.filterKeys { it != null && it >= today }.toSortedMap(compareBy { it }).map { (day, list) ->
                CalendarDay(day.toString(), dayTitle(day!!, today), list)
            }
            val past = byDay.filterKeys { it != null && it < today }.toSortedMap(compareByDescending { it }).values.flatten()
            return ahead + listOfNotNull(past.takeIf { it.isNotEmpty() }?.let { CalendarDay("recent", "Recently aired", it) })
        }

        fun dayTitle(day: LocalDate, today: LocalDate): String = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> DAY.format(day)
        }

        /** The card's second line: "S2 · E1 · Premiere", or the time it airs. */
        fun caption(e: CalendarEntry, zone: ZoneId = ZoneId.systemDefault()): String? {
            val i = e.item
            val number = if (i.seasonNumber != null && i.episodeNumber != null) "S${i.seasonNumber} · E${i.episodeNumber}" else null
            val badge = when {
                CalendarBadge.SERIES_PREMIERE in e.badges -> "Premiere"
                CalendarBadge.SEASON_PREMIERE in e.badges -> "Season premiere"
                CalendarBadge.FINALE in e.badges -> "Finale"
                else -> null
            }
            val time = e.airAtEpochMs?.let { TIME.format(Instant.ofEpochMilli(it).atZone(zone)) }
            return listOfNotNull(number, badge ?: time).joinToString(" · ").ifEmpty { null }
        }
    }
}
