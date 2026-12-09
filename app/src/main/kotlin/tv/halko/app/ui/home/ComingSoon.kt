// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.HomeRow
import tv.halko.app.ui.library.CalendarDay

/**
 * Home's Coming soon row, from the servers' calendars: what airs from now until [DAYS] days ahead, one card for each show
 * (its next episode) and one for each film, soonest first.
 */
object ComingSoon {
    const val DAYS = 14L
    const val LIMIT = 20

    private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

    fun row(entries: List<CalendarEntry>, today: LocalDate, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): HomeRow? {
        val last = today.plusDays(DAYS)
        val ahead = entries.mapNotNull { e ->
            val day = runCatching { LocalDate.parse(e.day) }.getOrNull() ?: return@mapNotNull null
            if (day < today || day > last) return@mapNotNull null
            // Earlier today and already out: it belongs to the server's own rows now, not to what's coming.
            if ((e.airAtEpochMs ?: Long.MAX_VALUE) <= nowMs) return@mapNotNull null
            e to day
        }.sortedWith(compareBy<Pair<CalendarEntry, LocalDate>> { it.second }
            .thenBy { it.first.airAtEpochMs ?: Long.MAX_VALUE }
            .thenBy { it.first.item.seasonNumber ?: 0 }
            .thenBy { it.first.item.episodeNumber ?: 0 })
        val shown = ahead.distinctBy { (e, _) -> showKey(e) }.take(LIMIT)
        if (shown.isEmpty()) return null
        return HomeRow(
            HomeRow.Kind.COMING_SOON,
            shown.map { it.first.item },
            captions = shown.associate { (e, day) -> e.item.ref to caption(e, day, today, zone) },
        )
    }

    /** "Tomorrow · S2 · E1", "Thu 18 Dec · Season premiere", "Today · 20:30". */
    fun caption(e: CalendarEntry, day: LocalDate, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val whenLabel = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> SHORT_DAY.format(day)
        }
        return listOfNotNull(whenLabel, CalendarDay.caption(e, zone)).joinToString(" · ")
    }

    /** A show's episodes share a card; a film, or an episode with no show named, has its own. */
    private fun showKey(e: CalendarEntry): String {
        val i = e.item
        val show = i.showTitle?.takeIf { i.type == MediaType.EPISODE && it.isNotBlank() } ?: return key(i.ref)
        return "show:" + show.lowercase()
    }

    private fun key(ref: MediaRef) = "${ref.source.value}/${ref.itemId}"
}
