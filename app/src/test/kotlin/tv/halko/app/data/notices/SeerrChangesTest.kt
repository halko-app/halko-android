// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.discover.SeerrRequest

/**
 * Telling a profile what changed in its Seerr requests, by comparing each read with the last one. Seerr's codes: a
 * request is 1 pending, 2 approved, 3 declined, 4 failed, 5 completed; its title 3 processing, 4 partly available,
 * 5 available, 7 deleted.
 */
class SeerrChangesTest {
    private val server = "http://192.168.1.20:5055/"
    private val user = 7L

    private fun movie(id: Long, status: Int, media: Int = 3) = SeerrRequest(id, MediaType.MOVIE, 600 + id, status, media)
    private fun show(id: Long, status: Int, media: Int, vararg seasons: Int) =
        SeerrRequest(id, MediaType.SHOW, 1300 + id, status, media, seasons.toList())

    private fun compare(watch: SeerrWatch?, vararg fetched: SeerrRequest, gone: Set<Long> = emptySet()) =
        SeerrChanges.compare(watch, server, user, fetched.toList(), gone)

    private fun told(watch: SeerrWatch?, vararg fetched: SeerrRequest) = compare(watch, *fetched).second.map { it.request.id to it.kind }

    private fun baseline(vararg fetched: SeerrRequest) = compare(null, *fetched).first

    @Test
    fun `the first read is only a baseline`() {
        val (watch, changes) = compare(null, movie(1, status = 5, media = 5), movie(2, status = 1), movie(3, status = 3))
        assertTrue(changes.isEmpty())
        assertEquals(setOf(1L, 2L, 3L), watch.seen.keys)
        assertEquals(3L, watch.highestId)
    }

    @Test
    fun `approved, then ready, are each told`() {
        val w = baseline(movie(1, status = 1))
        val (approved, c1) = compare(w, movie(1, status = 2))
        assertEquals(listOf(1L to NoticeKind.REQUEST_APPROVED), c1.map { it.request.id to it.kind })
        assertEquals(listOf(1L to NoticeKind.REQUEST_READY), told(approved, movie(1, status = 5, media = 5)))
    }

    @Test
    fun `several steps in one gap are told as the last one`() {
        val w = baseline(movie(1, status = 1))
        assertEquals(listOf(1L to NoticeKind.REQUEST_READY), told(w, movie(1, status = 5, media = 5)))
    }

    @Test
    fun `a request approved the moment it was made isn't told`() {
        val w = baseline(movie(1, status = 5, media = 5))
        assertTrue(told(w, movie(2, status = 2), movie(1, status = 5, media = 5)).isEmpty())
    }

    @Test
    fun `a new request that was ready or declined before the next read is told`() {
        val w = baseline(movie(1, status = 1))
        assertEquals(
            listOf(2L to NoticeKind.REQUEST_READY, 3L to NoticeKind.REQUEST_DECLINED),
            told(w, movie(2, status = 5, media = 5), movie(3, status = 3)),
        )
    }

    @Test
    fun `an older request seen for the first time is only noted`() {
        // It was outside the newest few at the baseline, and came back to the top.
        val w = baseline(movie(5, status = 1))
        val (after, changes) = compare(w, movie(4, status = 5, media = 5))
        assertTrue(changes.isEmpty())
        assertEquals(SeerrStage.READY, after.seen.getValue(4).stage)
    }

    @Test
    fun `a declined request is told, a failed one isn't`() {
        val w = baseline(movie(1, status = 1), movie(2, status = 2))
        assertEquals(listOf(1L to NoticeKind.REQUEST_DECLINED), told(w, movie(1, status = 3), movie(2, status = 4)))
    }

    @Test
    fun `a request completed because its title was deleted isn't ready`() {
        val w = baseline(movie(1, status = 2))
        assertTrue(told(w, movie(1, status = 5, media = 7)).isEmpty())
    }

    @Test
    fun `an older Seerr leaves the request approved and the title available`() {
        val w = baseline(movie(1, status = 2))
        assertEquals(listOf(1L to NoticeKind.REQUEST_READY), told(w, movie(1, status = 2, media = 5)))
    }

    @Test
    fun `a show is partly ready once, then ready when every season asked for is in`() {
        val w0 = baseline(show(1, status = 2, media = 3, 2, 2, 2))
        val (w1, c1) = compare(w0, show(1, status = 2, media = 4, 5, 2, 2))
        assertEquals(listOf(NoticeKind.REQUEST_PARTLY_READY), c1.map { it.kind })
        val (w2, c2) = compare(w1, show(1, status = 2, media = 4, 5, 5, 2))
        assertTrue(c2.isEmpty())
        assertEquals(listOf(NoticeKind.REQUEST_READY), compare(w2, show(1, status = 5, media = 4, 5, 5, 5)).second.map { it.kind })
    }

    @Test
    fun `a show whose other seasons were already there isn't partly ready`() {
        // Asked for season 3 of a show with seasons 1 and 2 in: the show is partly available, the request isn't.
        val w = baseline(show(1, status = 1, media = 4, 1))
        assertTrue(told(w, show(1, status = 2, media = 4, 2)).map { it.second }.none { it == NoticeKind.REQUEST_PARTLY_READY })
    }

    @Test
    fun `each kind is told once for a request`() {
        // Ready, then the title was deleted and found again: told the first time only.
        val w0 = baseline(movie(1, status = 2))
        val (w1, _) = compare(w0, movie(1, status = 5, media = 5))
        val (w2, c2) = compare(w1, movie(1, status = 2, media = 3))
        assertTrue(c2.isEmpty())
        assertTrue(compare(w2, movie(1, status = 5, media = 5)).second.isEmpty())
    }

    @Test
    fun `another Seerr, or another account on it, starts again from a baseline`() {
        val w = baseline(movie(1, status = 1))
        val (other, changes) = SeerrChanges.compare(w, "http://seerr.example:5055/", user, listOf(movie(1, status = 5, media = 5)), emptySet())
        assertTrue(changes.isEmpty())
        assertEquals("http://seerr.example:5055/", other.server)
        assertTrue(SeerrChanges.compare(w, server, 8, listOf(movie(1, status = 5, media = 5)), emptySet()).second.isEmpty())
    }

    @Test
    fun `a request that isn't in this read keeps what was seen`() {
        val w = baseline(movie(1, status = 1), movie(2, status = 1))
        val (after, _) = compare(w, movie(2, status = 2))
        assertEquals(SeerrStage.PENDING, after.seen.getValue(1).stage)
    }

    @Test
    fun `a request that has gone is forgotten`() {
        val w = baseline(movie(1, status = 2), movie(2, status = 1))
        assertEquals(setOf(2L), compare(w, movie(2, status = 1), gone = setOf(1)).first.seen.keys)
    }

    @Test
    fun `approved requests off the newest page are looked up, a few at a time`() {
        val w = baseline(*(1L..15L).map { movie(it, status = 2) }.toTypedArray(), movie(16, status = 1), movie(17, status = 5, media = 5))
        val page = listOf(movie(15, status = 2))
        val look = SeerrChanges.toLookUp(w, page, max = 10)
        // The newest first; not one on the page, nor one pending (any change to it moves it to the top) or finished.
        assertEquals((14L downTo 5L).toList(), look)
        assertTrue(SeerrChanges.toLookUp(null, page).isEmpty())
    }

    @Test
    fun `what is seen stays bounded, finished requests going first`() {
        val many = (1L..SeerrChanges.MAX_SEEN + 50).map { movie(it, status = 5, media = 5) } + movie(1_000, status = 2)
        val w = SeerrChanges.compare(null, server, user, many, emptySet()).first
        assertEquals(SeerrChanges.MAX_SEEN, w.seen.size)
        assertTrue(1_000L in w.seen)
        assertTrue(1L !in w.seen)
    }

    @Test
    fun `a request saved before lookups were recorded still decodes`() {
        val old = """{"stage":"APPROVED"}"""
        val seen = kotlinx.serialization.json.Json.decodeFromString(SeerrSeen.serializer(), old)
        assertEquals(SeerrSeen(SeerrStage.APPROVED), seen)
    }
}
