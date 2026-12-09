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
    fun titlesAreMatchedAtOnceNotOneAfterAnother() = runTest {
        val titles = listOf("A", "B", "C", "D")
        val servers = listOf("Den", "Media box", "Attic")
        val found = run(titles, servers, mapOf("Attic" to titles.toSet()), parallel = 4)
        assertEquals(titles.map { it to "item Attic/$it" }, found)
        // One after another this was 4 titles × (3 lookups + 1 fetch) × 200 ms = 3.2 s; each title on its own is 0.8 s.
        assertEquals(800L, currentTime)
    }

    @Test
    fun aServerIsNotAskedOnceAnEarlierOneHasTheTitle() = runTest {
        val asked = mutableListOf<String>()
        WatchlistMatch.match(
            listOf("A", "B"), listOf("Den", "Media box"),
            find = { s, t -> asked += "$s/$t"; if (s == "Den" || t == "B") "$s/$t" else null },
            fetch = { _, ref: String -> "item $ref" },
        )
        assertEquals(listOf("Den/A", "Den/B"), asked.sorted())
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
    fun noMoreTitlesAreMatchedAtOnceThanAllowed() = runTest {
        var running = 0
        var most = 0
        val found = WatchlistMatch.match(
            (1..20).toList(), listOf("Den", "Media box"),
            find = { s, t -> running++; most = maxOf(most, running); delay(100); running--; if (s == "Media box") "$s/$t" else null },
            fetch = { _, ref: String -> running++; most = maxOf(most, running); delay(100); running--; "item $ref" },
            parallel = 4,
        )
        assertEquals(20, found.size)
        assertEquals(4, most)
    }
}
