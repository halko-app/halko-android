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
        val server = FakeServer(total = 25)
        val seen = mutableListOf<Map<String, String>>()
        runBlocking {
            PlexSync.forEachPage(
                { path, params -> seen += params; server.fetch(path, params) },
                "/library/sections/1/all",
                mapOf("type" to "1", "lastViewedAt>>" to "123"),
                pageSize = 10,
            ) {}
        }
        assertEquals(listOf("0", "10", "20"), seen.map { it["X-Plex-Container-Start"] })
        assertTrue(seen.all { it["lastViewedAt>>"] == "123" && it["type"] == "1" })
    }

    @Test
    fun aServerThatIgnoresTheStartFailsTheReadInsteadOfLooping() {
        var asked = 0
        val failure = runCatching {
            runBlocking {
                PlexSync.forEachPage(
                    { _, _ ->
                        asked++
                        PlexContainer(size = 10, metadata = (0 until 10).map { PlexMetadata(ratingKey = it.toString()) })
                    },
                    "/library/sections/1/all",
                    emptyMap(),
                    pageSize = 10,
                ) {}
            }
        }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(2, asked)
    }

    @Test
    fun aServerThatSendsTwoPagesInTurnAlsoFailsTheRead() {
        var asked = 0
        val failure = runCatching {
            runBlocking {
                PlexSync.forEachPage(
                    { _, _ ->
                        val from = if (asked++ % 2 == 0) 0 else 10
                        PlexContainer(size = 10, metadata = (from until from + 10).map { PlexMetadata(ratingKey = it.toString()) })
                    },
                    "/library/sections/1/all",
                    emptyMap(),
                    pageSize = 10,
                ) {}
            }
        }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(3, asked)
    }
}
