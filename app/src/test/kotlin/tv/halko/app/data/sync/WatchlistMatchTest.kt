// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistMatchTest {

    /** Every lookup and every fetch takes 200 ms; [has] says which server holds which title. */
    private suspend fun run(titles: List<String>, servers: List<String>, has: Map<String, Set<String>>, parallel: Int = 8) =
        WatchlistMatch.match(
            titles, servers,
            find = { s, t -> delay(200); if (t in has[s].orEmpty()) "$s/$t" else null },
            fetch = { s, ref -> delay(200); if (s == "broken") null else "item $ref" },
            parallel = parallel,
        )

    @Test
    fun titlesAreFoundOnTheServersAtOnceNotOneAfterAnother() = runTest {
        val titles = listOf("A", "B", "C", "D", "E")
        val servers = listOf("Den", "Media box", "Attic")
        val found = run(titles, servers, mapOf("Attic" to titles.toSet()))
        assertEquals(titles.map { it to "item Attic/$it" }, found)
        // One after another this was 5 titles × (3 lookups + 1 fetch) × 200 ms = 4 s.
        assertTrue("took ${currentTime} ms", currentTime <= 1_000)
    }

    @Test
    fun theFirstServerInOrderThatHasATitleWins() = runTest {
        val found = run(listOf("A"), listOf("Den", "Media box"), mapOf("Den" to setOf("A"), "Media box" to setOf("A")))
        assertEquals(listOf("A" to "item Den/A"), found)
    }

    @Test
    fun aServerThatFindsButCannotFetchFallsThroughToTheNext() = runTest {
        val found = run(listOf("A"), listOf("broken", "Den"), mapOf("broken" to setOf("A"), "Den" to setOf("A")))
        assertEquals(listOf("A" to "item Den/A"), found)
    }

    @Test
    fun aTitleNoServerHasIsLeftOutAndTheOrderIsKept() = runTest {
        val found = run(listOf("A", "B", "C"), listOf("Den"), mapOf("Den" to setOf("C", "A")))
        assertEquals(listOf("A" to "item Den/A", "C" to "item Den/C"), found)
    }

    @Test
    fun noMoreRequestsRunAtOnceThanAllowed() = runTest {
        var running = 0
        var most = 0
        WatchlistMatch.match(
            (1..20).toList(), listOf("Den", "Media box"),
            find = { _, _ -> running++; most = maxOf(most, running); delay(100); running--; null as String? },
            fetch = { _, _: String -> "x" },
            parallel = 4,
        )
        assertEquals(4, most)
    }
}
