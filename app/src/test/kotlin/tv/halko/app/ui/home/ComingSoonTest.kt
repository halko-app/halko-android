// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class ComingSoonTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 9)
    private val noon = today.atTime(12, 0).toInstant(zone).toEpochMilli()

    private fun episode(id: String, show: String, season: Int, number: Int, day: LocalDate, at: Long? = null, badges: Set<CalendarBadge> = emptySet()) =
        CalendarEntry(
            MediaItem(
                MediaRef(SourceId("den"), id), MediaType.EPISODE, "Episode $number",
                showTitle = show, seasonNumber = season, episodeNumber = number,
            ),
            day.toString(), at, badges,
        )

    private fun film(id: String, day: LocalDate) =
        CalendarEntry(MediaItem(MediaRef(SourceId("den"), id), MediaType.MOVIE, "Film $id"), day.toString())

    @Test
    fun `one card a show, its next episode, soonest first`() {
        val row = ComingSoon.row(
            listOf(
                episode("b2", "Beacon", 1, 2, today.plusDays(8)),
                episode("a5", "Atlas", 2, 5, today.plusDays(3)),
                episode("b1", "Beacon", 1, 1, today.plusDays(1)),
                film("f", today.plusDays(2)),
            ),
            today, noon, zone,
        )!!
        assertEquals(listOf("b1", "f", "a5"), row.items.map { it.ref.itemId })
    }

    @Test
    fun `past days, days too far ahead and what aired earlier today are left out`() {
        val row = ComingSoon.row(
            listOf(
                episode("old", "Atlas", 1, 1, today.minusDays(1)),
                episode("far", "Beacon", 1, 1, today.plusDays(ComingSoon.DAYS + 1)),
                episode("aired", "Cove", 1, 1, today, at = noon - 60_000),
                episode("tonight", "Dune Sea", 1, 1, today, at = noon + 8 * 3_600_000),
            ),
            today, noon, zone,
        )!!
        assertEquals(listOf("tonight"), row.items.map { it.ref.itemId })
    }

    @Test
    fun `nothing coming makes no row`() {
        assertNull(ComingSoon.row(emptyList(), today, noon, zone))
    }

    @Test
    fun `each card says when`() {
        val tomorrow = episode("b1", "Beacon", 2, 1, today.plusDays(1), badges = setOf(CalendarBadge.SEASON_PREMIERE))
        val later = episode("a5", "Atlas", 2, 5, today.plusDays(5))
        val row = ComingSoon.row(listOf(tomorrow, later), today, noon, zone)!!
        assertEquals("Tomorrow · S2E1 · New", row.captions[tomorrow.item.ref])
        assertEquals(true, row.captions[later.item.ref]!!.endsWith(" · S2E5"))
    }

    @Test
    fun `the row's cards don't play`() {
        val row = ComingSoon.row(listOf(film("f", today.plusDays(2))), today, noon, zone)!!
        assertEquals(false, row.rowContext().playable)
    }

    @Test
    fun `a badge that would be cut off is left out`() {
        val tomorrowFinale = episode("s", "Scrubs", 2, 11, today.plusDays(1), badges = setOf(CalendarBadge.FINALE))
        val todayFinale = episode("n", "NCIS", 3, 10, today, at = noon + 3_600_000, badges = setOf(CalendarBadge.FINALE))
        val row = ComingSoon.row(listOf(tomorrowFinale, todayFinale), today, noon, zone)!!
        assertEquals("Tomorrow · S2E11", row.captions[tomorrowFinale.item.ref])
        assertEquals("Today · S3E10 · Finale", row.captions[todayFinale.item.ref])
    }
}
