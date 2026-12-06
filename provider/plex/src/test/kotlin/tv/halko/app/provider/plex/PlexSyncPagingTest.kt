// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexSyncPagingTest {

    /** A server holding [total] titles that honours the container window and reports [totalSize] when asked to. */
    private class FakeServer(val total: Int, val reportsTotal: Boolean = true) {
        val requests = mutableListOf<Pair<Int, Int>>()
        suspend fun fetch(path: String, params: Map<String, String>): PlexContainer {
            val start = params.getValue("X-Plex-Container-Start").toInt()
            val size = params.getValue("X-Plex-Container-Size").toInt()
            requests += start to size
            val n = (total - start).coerceIn(0, size)
            return PlexContainer(
                size = n,
                totalSize = total.takeIf { reportsTotal },
                metadata = (start until start + n).map { PlexMetadata(ratingKey = it.toString()) },
            )
        }
    }

    private fun readAll(server: FakeServer, pageSize: Int): List<String> = runBlocking {
        val keys = mutableListOf<String>()
        PlexSync.forEachPage(server::fetch, "/library/sections/1/all", mapOf("type" to "1"), pageSize) { page -> keys += page.map { it.ratingKey } }
        keys
    }

    @Test
    fun readsEveryTitleOnceAPageAtATime() {
        val server = FakeServer(total = 1_250)
        assertEquals((0 until 1_250).map { it.toString() }, readAll(server, 500))
        assertEquals(listOf(0 to 500, 500 to 500, 1_000 to 500), server.requests)
    }

    @Test
    fun stopsWithoutAnotherRequestWhenTheTotalIsAnExactMultiple() {
        val server = FakeServer(total = 1_000)
        assertEquals(1_000, readAll(server, 500).size)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun anEmptyLibraryAsksOnce() {
        val server = FakeServer(total = 0)
        assertTrue(readAll(server, 500).isEmpty())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun withoutAReportedTotalItStopsAtTheFirstShortPage() {
        val server = FakeServer(total = 1_250, reportsTotal = false)
        assertEquals(1_250, readAll(server, 500).size)
        assertEquals(3, server.requests.size)
    }

    @Test
    fun aPageIsNeverBiggerThanThePageSize() {
        val server = FakeServer(total = 10_000)
        readAll(server, PlexSync.PAGE_SIZE)
        assertTrue(server.requests.all { it.second == PlexSync.PAGE_SIZE })
    }

    @Test
    fun keepsTheCallersOwnFiltersOnEveryPage() {
        val seen = mutableListOf<Map<String, String>>()
        runBlocking {
            PlexSync.forEachPage(
                { _, params -> seen += params; PlexContainer(size = 0) },
                "/library/sections/1/all",
                mapOf("type" to "1", "lastViewedAt>>" to "123"),
            ) {}
        }
        assertEquals("123", seen.single()["lastViewedAt>>"])
        assertEquals("0", seen.single()["X-Plex-Container-Start"])
    }
}
