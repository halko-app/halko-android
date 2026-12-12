// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.core.model.SourceId

/** Keeping a profile's notifications in step with its servers. */
class NoticeMergeTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_000 * day

    private fun notice(id: String, at: Long = now - 60_000, read: Boolean = false) =
        Notice(id, NoticeKind.REQUEST_READY, "Title $id", atEpochMs = at, read = read, opens = NoticeTarget.Item(MediaRef(SourceId("den"), "movie:$id")))

    @Test
    fun theFirstReadIsNewUntilTheListIsOpened() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a"), notice("b", read = true)), now)
        // Read on the server already: not new.
        assertEquals(1, d.newCount)
        assertEquals(0, d.copy(openedAt = now).newCount)
    }

    @Test
    fun oneAlreadyOldWhenFirstSeenIsNeverNew() {
        // The first read after an update brings in months of unread notices: only the recent ones are new.
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("recent", at = now - day), notice("old", at = now - 30 * day)), now)
        assertEquals(1, d.newCount)
        assertEquals(0L, d.items.first { it.notice.id == "old" }.arrivedAt)
    }

    @Test
    fun aServerWithItsInboxTurnedOffLosesWhatWasKept() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a")), now)
        assertTrue(NoticeMerge.merge(d, "den", emptyList(), now).items.isEmpty())
    }

    @Test
    fun aNoticeKeepsWhenItFirstArrived() {
        val first = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a")), now).copy(openedAt = now)
        val again = NoticeMerge.merge(first, "den", listOf(notice("b"), notice("a")), now + 60_000)
        assertEquals(now, again.items.first { it.notice.id == "a" }.arrivedAt)
        assertEquals(1, again.newCount)
    }

    @Test
    fun aReadHereStandsUntilTheServerHasIt() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a")), now)
        val read = NoticeMerge.markRead(d, setOf("den" to "a"))
        assertEquals(setOf("a"), read.unsent["den"])
        // The server's list was read before the mark reached it.
        val after = NoticeMerge.merge(read, "den", listOf(notice("a")), now)
        assertTrue(after.items.single().notice.read)
        // Sent: nothing waits, and it stays read.
        val sent = NoticeMerge.sent(after, "den", listOf("a"))
        assertTrue(sent.unsent.isEmpty())
        assertTrue(NoticeMerge.merge(sent, "den", listOf(notice("a")), now).items.single().notice.read)
    }

    @Test
    fun aReadOnTheServerShowsHere() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a")), now)
        assertTrue(NoticeMerge.merge(d, "den", listOf(notice("a", read = true)), now).items.single().notice.read)
    }

    @Test
    fun aRemovedOneStaysOutWhileTheServerListsIt() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a"), notice("b")), now)
        val removed = NoticeMerge.remove(d, "den" to "a")
        // Marked read on the server too.
        assertEquals(setOf("a"), removed.unsent["den"])
        val again = NoticeMerge.merge(removed, "den", listOf(notice("a"), notice("b")), now)
        assertEquals(listOf("b"), again.items.map { it.notice.id })
        // Gone from the server: no need to remember it.
        assertTrue(NoticeMerge.merge(again, "den", listOf(notice("b")), now).removed.isEmpty())
    }

    @Test
    fun eachServerKeepsItsOwnNewestAndTheOldGo() {
        val many = (1..150).map { notice("n$it", at = now - it * 60_000L) }
        val d = NoticeMerge.merge(NoticeData(), "den", many.take(100), now)
        val both = NoticeMerge.merge(d, "attic", listOf(notice("x"), notice("old", at = now - 91 * day)), now)
        assertEquals(100, both.items.count { it.origin == "den" })
        assertEquals(listOf("x"), both.items.filter { it.origin == "attic" }.map { it.notice.id })
        // Newest first across servers.
        assertEquals(both.items.sortedByDescending { it.notice.atEpochMs }, both.items)
        // Another server's read doesn't touch this one's.
        assertEquals(100, NoticeMerge.merge(both, "attic", emptyList(), now).items.size)
    }

    @Test
    fun aServerTakenOffTheProfileTakesItsNoticesWithIt() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a")), now)
            .let { NoticeMerge.merge(it, "attic", listOf(notice("b")), now) }
            .let { NoticeMerge.markRead(it, setOf("attic" to "b")) }
        val kept = NoticeMerge.keepOrigins(d, setOf("den"))
        assertEquals(listOf("den"), kept.items.map { it.origin })
        assertTrue(kept.unsent.isEmpty())
    }

    @Test
    fun aStoredListSurvivesAndADamagedOneReadsAsEmpty() {
        val d = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a"), Notice("d", NoticeKind.REQUEST_DECLINED, "T", "No room", atEpochMs = now, opens = NoticeTarget.Title(MediaType.SHOW, 1399))), now)
        val json = kotlinx.serialization.json.Json.encodeToString(NoticeData.serializer(), d)
        assertEquals(d, NoticeCentre.decode(json))
        assertEquals(NoticeData(), NoticeCentre.decode("{not json"))
    }

    @Test
    fun `a server's notices age out even when it hasn't answered`() {
        val data = NoticeMerge.merge(NoticeData(), "den", listOf(notice("a", now)), now)
        assertEquals(1, data.items.size)
        assertTrue(NoticeMerge.ageOut(data, now + 189 * day).items.isEmpty())
    }
}
