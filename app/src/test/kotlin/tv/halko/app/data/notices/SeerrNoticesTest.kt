// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.discover.SeerrRequest
import tv.halko.app.discover.SeerrTitle
import java.io.IOException

/** A profile's Seerr requests turned into notifications, against a Seerr kept in memory. */
class SeerrNoticesTest {
    private val now = 1_000_000_000L

    private class FakeSeerr(var requests: List<SeerrRequest>) : SeerrReader {
        override val seerrId = "s1"
        override val server = "http://192.168.1.20:5055/"
        override val userId = 7L
        var pageSize = 20
        val looked = mutableListOf<Long>()
        var titlesFail = false
        /** Titles Seerr answers with an error or without a name. */
        val broken = mutableSetOf<Long>()
        override val signIn = "cookie-1"
        override suspend fun page(take: Int) = requests.sortedByDescending { it.id }.take(minOf(take, pageSize))
        override suspend fun byId(id: Long) = requests.firstOrNull { it.id == id }.also { looked += id }
        override suspend fun title(type: MediaType, tmdbId: Long): SeerrTitle? {
            if (titlesFail) throw IOException("no route")
            if (tmdbId in broken) throw tv.halko.app.discover.SeerrNotFound()
            if (tmdbId == 0L) return null
            return SeerrTitle("Title $tmdbId", "https://image.tmdb.org/t/p/w342/$tmdbId.jpg")
        }
    }

    private fun movie(id: Long, status: Int, media: Int = 3) = SeerrRequest(id, MediaType.MOVIE, 600 + id, status, media)

    @Test
    fun `a request that became ready is told in Halko's terms, opening its title`() = runBlocking {
        val seerr = FakeSeerr(listOf(movie(1, status = 2)))
        val (watch, first) = SeerrNotices.check(null, seerr, now)
        assertTrue(first.isEmpty())
        seerr.requests = listOf(movie(1, status = 5, media = 5))
        val n = SeerrNotices.check(watch, seerr, now + 1).second.single()
        assertEquals("request:s1:1:request_ready", n.id)
        assertEquals(NoticeKind.REQUEST_READY, n.kind)
        assertEquals("Title 601", n.title)
        assertEquals("https://image.tmdb.org/t/p/w342/601.jpg", n.poster)
        assertEquals(now + 1, n.atEpochMs)
        assertEquals(NoticeTarget.Title(MediaType.MOVIE, 601), n.opens)
        assertEquals(NoticeTarget.Title(MediaType.MOVIE, 601), n.about)
    }

    @Test
    fun `an approved request that fell off the newest page is read by itself`() = runBlocking {
        val seerr = FakeSeerr(listOf(movie(1, status = 2), movie(2, status = 1), movie(3, status = 1)))
        val (watch, _) = SeerrNotices.check(null, seerr, now)
        // Only the newest two fit now; the approved one arrived without its request changing (an older Seerr).
        seerr.pageSize = 2
        seerr.requests = listOf(movie(1, status = 2, media = 5), movie(2, status = 1), movie(3, status = 1))
        val told = SeerrNotices.check(watch, seerr, now + 1).second
        assertEquals(listOf(1L), seerr.looked)
        assertEquals(listOf("request:s1:1:request_ready"), told.map { it.id })
    }

    @Test
    fun `one deleted since is forgotten`() = runBlocking {
        val seerr = FakeSeerr(listOf(movie(1, status = 2), movie(2, status = 1)))
        val (watch, _) = SeerrNotices.check(null, seerr, now)
        seerr.pageSize = 1
        seerr.requests = listOf(movie(2, status = 1))
        assertEquals(setOf(2L), SeerrNotices.check(watch, seerr, now + 1).first.seen.keys)
    }

    @Test(expected = IOException::class)
    fun `when a name can't be read nothing is taken in, so the next check tells it`() = runBlocking<Unit> {
        val seerr = FakeSeerr(listOf(movie(1, status = 2)))
        val (watch, _) = SeerrNotices.check(null, seerr, now)
        seerr.requests = listOf(movie(1, status = 5, media = 5))
        seerr.titlesFail = true
        SeerrNotices.check(watch, seerr, now + 1)
    }

    @Test
    fun `a title Seerr can't name holds back only its own news, which is told once it can`() = runBlocking {
        val seerr = FakeSeerr(listOf(movie(1, status = 2), movie(2, status = 1)))
        val (watch, _) = SeerrNotices.check(null, seerr, now)
        seerr.requests = listOf(movie(1, status = 5, media = 5), movie(2, status = 3))
        seerr.broken += 601
        val (held, told) = SeerrNotices.check(watch, seerr, now + 1)
        assertEquals(listOf("request:s1:2:request_declined"), told.map { it.id })
        seerr.broken.clear()
        val (_, later) = SeerrNotices.check(held, seerr, now + 2)
        assertEquals(listOf("request:s1:1:request_ready"), later.map { it.id })
    }

    @Test
    fun `a new request whose name can't be read is told later too`() = runBlocking {
        val seerr = FakeSeerr(listOf(movie(1, status = 1)))
        val (watch, _) = SeerrNotices.check(null, seerr, now)
        seerr.requests = listOf(movie(1, status = 1), movie(2, status = 5, media = 5))
        seerr.broken += 602
        val (held, told) = SeerrNotices.check(watch, seerr, now + 1)
        assertTrue(told.isEmpty())
        seerr.broken.clear()
        seerr.requests += movie(3, status = 1)
        seerr.pageSize = 1
        val (next, later) = SeerrNotices.check(held, seerr, now + 2)
        assertEquals(listOf(2L), seerr.looked)
        assertEquals(listOf("request:s1:2:request_ready"), later.map { it.id })
        assertTrue(SeerrChanges.toLookUp(next, emptyList()).isEmpty())
    }

    @Test
    fun `eleven approved requests off the page all get a turn within two checks`() = runBlocking {
        val seerr = FakeSeerr((1L..12L).map { movie(it, status = 2) })
        val baseline = SeerrNotices.check(null, seerr, now).first
        seerr.pageSize = 1
        val next = SeerrNotices.check(baseline, seerr, now + 1).first
        assertEquals(10, seerr.looked.size)
        SeerrNotices.check(next, seerr, now + 2)
        assertEquals((1L..11L).toSet(), seerr.looked.toSet())
    }
}
