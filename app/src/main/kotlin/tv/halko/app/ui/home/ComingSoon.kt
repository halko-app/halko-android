// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.HomeRow

/**
 * Home's Coming soon row, from the servers' calendars: what airs from now until [DAYS] days ahead, one card for each show
 * (its next episode) and one for each film, soonest first.
 */
object ComingSoon {
    const val DAYS = 14L
    const val LIMIT = 20

    /** About what fits under a poster on the TV. */
    private const val MAX_CAPTION = 22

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
            captions = shown.associate { (e, day) -> e.item.ref to caption(e, day, today) },
        )
    }

    /**
     * "Tomorrow · S2E1 · New", "Thu 18 Dec · S2E5 · Finale", "Today": short enough for a poster's width, so the
     * air time and long badges are left to the Calendar.
     */
    fun caption(e: CalendarEntry, day: LocalDate, today: LocalDate): String {
        val whenLabel = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> SHORT_DAY.format(day)
        }
        val i = e.item
        val number = if (i.seasonNumber != null && i.episodeNumber != null) "S${i.seasonNumber}E${i.episodeNumber}" else null
        val badge = when {
            CalendarBadge.FINALE in e.badges -> "Finale"
            CalendarBadge.SERIES_PREMIERE in e.badges || CalendarBadge.SEASON_PREMIERE in e.badges -> "New"
            else -> null
        }
        val full = listOfNotNull(whenLabel, number, badge).joinToString(" · ")
        // A badge that would be cut off mid-word goes instead; the Calendar still has it.
        return if (full.length <= MAX_CAPTION) full else listOfNotNull(whenLabel, number).joinToString(" · ")
    }

    /**
     * A show's episodes share a card, and so does a film that two servers list: by its TMDB or IMDb id, else by title
     * and year. An episode with no show named has its own.
     */
    private fun showKey(e: CalendarEntry): String {
        val i = e.item
        if (i.type == MediaType.MOVIE) {
            return "film:" + (i.externalIds.tmdb?.let { "tmdb$it" } ?: i.externalIds.imdb ?: "${i.title.lowercase()}|${i.year}")
        }
        val show = i.showTitle?.takeIf { i.type == MediaType.EPISODE && it.isNotBlank() } ?: return key(i.ref)
        return "show:" + show.lowercase()
    }

    private fun key(ref: MediaRef) = "${ref.source.value}/${ref.itemId}"
}
