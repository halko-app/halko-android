// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.core.model.SourceId

/** Seerr's notices beside a server's, and one title told once. */
class NoticeRowsTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_000 * day
    private val matrix = NoticeTarget.Title(MediaType.MOVIE, 603)
    private val onDen = NoticeTarget.Item(MediaRef(SourceId("den"), "movie:9"))

    private fun seerrReady(at: Long = now) =
        Notice("request:1:request_ready", NoticeKind.REQUEST_READY, "The Matrix", atEpochMs = at, opens = matrix, about = matrix)

    private fun siloReady(id: String = "s1", kind: NoticeKind = NoticeKind.WATCHLIST_READY, at: Long = now, read: Boolean = false) =
        Notice(id, kind, "The Matrix", atEpochMs = at, read = read, opens = onDen, about = matrix)

    @Test
    fun `Seerr's notices are added to what is kept, each once`() {
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now)
        val again = NoticeMerge.add(d, NoticeMerge.SEERR, listOf(seerrReady()), now + 1)
        assertEquals(1, again.items.size)
        assertEquals(now, again.items.single().arrivedAt)
        assertEquals(1, again.newCount)
    }

    @Test
    fun `a server's check leaves Seerr's notices alone`() {
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now)
        assertEquals(1, NoticeMerge.merge(d, "den", emptyList(), now).items.size)
        assertEquals(1, NoticeMerge.keepOrigins(d, setOf("den")).items.size)
    }

    @Test
    fun `a read of Seerr's notice has no server to wait for`() {
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now)
        val read = NoticeMerge.markRead(d, setOf(d.items.single().key))
        assertTrue(read.items.single().notice.read)
        assertTrue(read.unsent.isEmpty())
        assertTrue(NoticeMerge.remove(d, d.items.single().key).let { it.unsent.isEmpty() && it.items.isEmpty() })
    }

    @Test
    fun `one title ready from two places is one row, at the first time, opening the server's copy`() {
        val seerr = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady(at = now)), now)
        val both = NoticeMerge.merge(seerr, "den", listOf(siloReady(at = now - 60_000)), now + 5)
        val row = both.rows.single()
        assertEquals(2, row.items.size)
        assertEquals(now - 60_000, row.notice.atEpochMs)
        assertEquals(onDen, row.notice.opens)
        // "Your request" says more than "from your watchlist".
        assertEquals(NoticeKind.REQUEST_READY, row.notice.kind)
        assertEquals(1, both.newCount)
    }

    @Test
    fun `the second telling doesn't light the dot again`() {
        val seen = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now).copy(openedAt = now + 1)
        val later = NoticeMerge.merge(seen, "den", listOf(siloReady(at = now + 60_000)), now + 60_000)
        assertEquals(0, later.newCount)
    }

    @Test
    fun `a row read in one place is read, and the rest are marked to match`() {
        val d = NoticeMerge.merge(NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now), "den", listOf(siloReady(read = true)), now)
        assertTrue(d.rows.single().notice.read)
        assertEquals(0, d.newCount)
        val spread = NoticeMerge.spreadReads(d)
        assertTrue(spread.items.all { it.notice.read })
        // Only the server is told; Seerr has nothing to tell.
        assertEquals(emptyMap<String, Set<String>>(), spread.unsent)
        val other = NoticeMerge.merge(NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady().copy(read = true)), now), "den", listOf(siloReady()), now)
        assertEquals(mapOf("den" to setOf("s1")), NoticeMerge.spreadReads(other).unsent)
    }

    @Test
    fun `what is kept, Seerr's watch with it, reads back the same, and an older list still reads`() {
        val watch = SeerrWatch("http://192.168.1.20:5055/", 7, 12, mapOf(12L to SeerrSeen(SeerrStage.READY, setOf(NoticeKind.REQUEST_READY))))
        val d = NoticeMerge.add(NoticeData(seerr = watch), NoticeMerge.SEERR, listOf(seerrReady()), now)
        val json = kotlinx.serialization.json.Json.encodeToString(NoticeData.serializer(), d)
        assertEquals(d, NoticeCentre.decode(json))
        assertEquals(5L, NoticeCentre.decode("""{"items":[],"openedAt":5}""").openedAt)
    }

    @Test
    fun `other news about the title, or the same news weeks apart, stays apart`() {
        val approved = Notice("request:1:request_approved", NoticeKind.REQUEST_APPROVED, "The Matrix", atEpochMs = now, about = matrix)
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady(), approved), now)
        assertEquals(2, d.rows.size)
        val apart = NoticeMerge.merge(NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now), "den", listOf(siloReady(at = now - 30 * day)), now)
        assertEquals(2, apart.rows.size)
        val unknown = NoticeMerge.merge(NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now), "den", listOf(siloReady().copy(about = null)), now)
        assertEquals(2, unknown.rows.size)
        assertFalse(unknown.rows.any { it.items.size > 1 })
    }

    @Test
    fun `Seerr's notices age out even when Seerr has nothing new`() {
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady(at = now)), now)
        assertTrue(NoticeMerge.ageOut(d, now + NoticeMerge.MAX_AGE_MS + day).items.isEmpty())
        assertEquals(1, NoticeMerge.ageOut(d, now + day).items.size)
    }

    @Test
    fun `a removed Seerr notice stays removed across checks`() {
        val d = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady()), now)
        val removed = NoticeMerge.keepOrigins(NoticeMerge.remove(d, d.items.single().key), setOf("den"))
        assertTrue(NoticeMerge.add(removed, NoticeMerge.SEERR, listOf(seerrReady()), now + 1).items.isEmpty())
    }

    @Test
    fun `a merged row is led by the server's notice when the words are the same`() {
        val seerr = NoticeMerge.add(NoticeData(), NoticeMerge.SEERR, listOf(seerrReady(at = now - 60_000)), now)
        val both = NoticeMerge.merge(seerr, "den", listOf(siloReady(kind = NoticeKind.REQUEST_READY, at = now)), now)
        assertEquals("den", both.rows.single().origin)
    }
}
