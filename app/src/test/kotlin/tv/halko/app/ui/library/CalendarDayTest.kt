// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.CalendarRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CalendarDayTest {
    private fun ep(source: String, show: String, s: Int, e: Int, day: String, at: Long? = null, badges: Set<CalendarBadge> = emptySet()) =
        CalendarEntry(
            MediaItem(MediaRef(SourceId(source), "$show$s$e"), MediaType.EPISODE, "Ep", showTitle = show, seasonNumber = s, episodeNumber = e),
            day, at, badges,
        )

    @Test
    fun groupsAheadByDayThenRecentNewestFirst() {
        val today = LocalDate.parse("2026-12-05")
        val days = CalendarDay.group(
            listOf(
                ep("a", "Old", 1, 1, "2026-12-01"),
                ep("a", "Older", 1, 1, "2026-11-30"),
                ep("a", "Now", 1, 2, "2026-12-05"),
                ep("a", "Next", 1, 3, "2026-12-06"),
                ep("a", "Later", 1, 4, "2026-12-09"),
            ),
            today,
        )
        assertEquals(listOf("Today", "Tomorrow", CalendarDay.dayTitle(LocalDate.parse("2026-12-09"), today), "Recently aired"), days.map { it.title })
        assertEquals(listOf("Old", "Older"), days.last().entries.map { it.item.showTitle })
    }

    @Test
    fun mergeKeepsOneCopyPreferringATime() {
        val merged = CalendarRepository.merge(
            listOf(ep("jf", "Show", 2, 1, "2026-12-05"), ep("silo", "show", 2, 1, "2026-12-05", at = 1L), ep("jf", "Show", 2, 2, "2026-12-12")),
        )
        assertEquals(listOf("silo", "jf"), merged.map { it.item.ref.source.value })
    }

    @Test
    fun captionShowsEpisodeAndBadge() {
        assertEquals("S2 · E1 · Season premiere", CalendarDay.caption(ep("a", "S", 2, 1, "2026-12-05", badges = setOf(CalendarBadge.SEASON_PREMIERE))))
        assertEquals("S2 · E3", CalendarDay.caption(ep("a", "S", 2, 3, "2026-12-05")))
    }
}
