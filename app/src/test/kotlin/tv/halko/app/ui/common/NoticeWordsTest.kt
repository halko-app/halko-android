// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.data.notices.StoredNotice
import java.time.LocalDateTime
import java.time.ZoneOffset

class NoticeWordsTest {
    private val zone = ZoneOffset.UTC
    private fun at(text: String) = LocalDateTime.parse(text).toInstant(zone).toEpochMilli()
    private val now = at("2026-12-10T12:00:00") // a Thursday

    @Test
    fun saysWhenInPlainWords() {
        assertEquals("Just now", NoticeWords.whenText(now - 20_000, now, zone))
        assertEquals("5 minutes ago", NoticeWords.whenText(now - 5 * 60_000, now, zone))
        assertEquals("2 hours ago", NoticeWords.whenText(at("2026-12-10T10:00:00"), now, zone))
        assertEquals("Yesterday", NoticeWords.whenText(at("2026-12-09T23:00:00"), now, zone))
        assertEquals("Monday", NoticeWords.whenText(at("2026-12-07T09:00:00"), now, zone))
        assertEquals("3 Dec", NoticeWords.whenText(at("2026-12-03T09:00:00"), now, zone))
        assertEquals("30 Dec 2025", NoticeWords.whenText(at("2025-12-30T09:00:00"), now, zone))
    }

    @Test
    fun eachKindHasItsOwnWords() {
        fun n(kind: NoticeKind, detail: String? = null) = Notice("1", kind, "Dune", detail, atEpochMs = now)
        assertEquals("Dune is ready to watch", NoticeWords.title(n(NoticeKind.REQUEST_READY)))
        assertEquals("You asked to be told", NoticeWords.why(n(NoticeKind.REQUEST_READY_TOLD)))
        assertEquals("Dune was declined", NoticeWords.title(n(NoticeKind.REQUEST_DECLINED)))
        assertEquals("“No room”", NoticeWords.why(n(NoticeKind.REQUEST_DECLINED, "No room")))
        assertEquals("Your request", NoticeWords.why(n(NoticeKind.REQUEST_DECLINED)))
        assertEquals("A new episode of Dune", NoticeWords.title(n(NoticeKind.NEW_EPISODE)))
        assertEquals("S2 · E1", NoticeWords.why(n(NoticeKind.NEW_EPISODE, "S2 · E1")))
    }

    @Test
    fun theRailSaysTheMostPressingThing() {
        assertEquals("Update available", NoticeWords.railLine(true, 3))
        assertEquals("1 new notification", NoticeWords.railLine(false, 1))
        assertEquals("2 new notifications", NoticeWords.railLine(false, 2))
        assertEquals("Profile and settings", NoticeWords.railLine(false, 0))
    }

    @Test
    fun newAndEarlierSplitAtTheLastOpening() {
        fun s(id: String, arrived: Long) = tv.halko.app.data.notices.NoticeRow(listOf(StoredNotice("den", Notice(id, NoticeKind.REQUEST_READY, id, atEpochMs = arrived), arrived)))
        val groups = NoticeWords.groups(listOf(s("a", 30), s("b", 10)), openedBefore = 20)
        assertEquals(listOf("New" to listOf("a"), "Earlier" to listOf("b")), groups.map { (k, v) -> k to v.map { it.notice.id } })
        assertEquals(listOf("Earlier"), NoticeWords.groups(listOf(s("b", 10)), 20).map { it.first })
    }
}
