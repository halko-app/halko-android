// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Which watchlist titles have come out, without Android. A title "comes out" on its stored date ([WatchlistEntry.released]:
 * at home, or in cinemas when there is no home date), and only counts when that was after it was added and recently, so
 * a list full of old films never sets anything off.
 */
object WatchlistOut {
    /** How long after its date a title still counts as just out. */
    const val RECENT_DAYS = 30L

    /** At most this many cards on the launcher's Watch Next row. */
    const val CARDS = 5

    private fun dateOf(e: WatchlistEntry): LocalDate? = e.released?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun addedOn(e: WatchlistEntry, zone: ZoneId): LocalDate = Instant.ofEpochMilli(e.addedAt).atZone(zone).toLocalDate()

    /** Out by [today], within [RECENT_DAYS], and after the day it was added. */
    fun isJustOut(e: WatchlistEntry, today: LocalDate, zone: ZoneId): Boolean {
        val date = dateOf(e) ?: return false
        return !date.isAfter(today) && !date.isBefore(today.minusDays(RECENT_DAYS)) && date.isAfter(addedOn(e, zone))
    }

    /** Titles just out that the viewer hasn't been told about, oldest date first. A title needs a name to be told. */
    fun toTell(entries: List<WatchlistEntry>, today: LocalDate, zone: ZoneId): List<WatchlistEntry> =
        entries.filter { !it.outNoted && it.title != null && isJustOut(it, today, zone) }.sortedBy { it.released }

    /** Titles for the launcher's Watch Next row: just out, newest date first, told or not. */
    fun cards(entries: List<WatchlistEntry>, today: LocalDate, zone: ZoneId): List<WatchlistEntry> =
        entries.filter { it.tmdb != null && it.title != null && isJustOut(it, today, zone) }
            .sortedByDescending { it.released }
            .take(CARDS)

    /** [data] with [told] marked as told, so each title is told once. */
    fun told(data: WatchlistData, told: List<WatchlistEntry>): WatchlistData =
        data.copy(entries = data.entries.map { e -> if (told.any { it.sameAs(e.type, e.ids) }) e.copy(outNoted = true) else e })

    /** "Out now from your watchlist: Dune", "…: A and B", "…: A, B and 3 more". */
    fun message(told: List<WatchlistEntry>): String {
        val names = told.mapNotNull { it.title }
        val shown = when (names.size) {
            0 -> return "Titles on your watchlist are out now"
            1 -> names[0]
            2 -> "${names[0]} and ${names[1]}"
            3 -> "${names[0]}, ${names[1]} and ${names[2]}"
            else -> "${names[0]}, ${names[1]} and ${names.size - 2} more"
        }
        return "Out now from your watchlist: $shown"
    }
}
