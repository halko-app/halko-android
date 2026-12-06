// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SharedReadTest {
    private var reads = 0
    private val shared = SharedRead<String, List<Int>>()

    private suspend fun read(key: String, revision: Int) = shared.get(key, revision) { reads++; listOf(reads) }

    @Test
    fun askersAtOnceShareOneRead() = runTest {
        val release = CompletableDeferred<Unit>()
        suspend fun slow() = shared.get("films", 1) { reads++; release.await(); listOf(7) }
        val first = async { slow() }
        val second = async { slow() }
        yield()
        release.complete(Unit)
        assertSame(first.await(), second.await())
        assertEquals(1, reads)
    }

    @Test
    fun keptUntilTheCatalogueChanges() = runTest {
        val films = read("films", 1)
        assertSame(films, read("films", 1))
        assertEquals(listOf(2), read("shows", 1))
        assertEquals(listOf(3), read("films", 2))
    }

    @Test
    fun oneReadAtATime() = runTest {
        var running = 0
        var most = 0
        suspend fun slow(key: String) = shared.get(key, 1) { running++; most = maxOf(most, running); yield(); running--; listOf(0) }
        val a = async { slow("a") }
        val b = async { slow("b") }
        a.await(); b.await()
        assertEquals(1, most)
    }
}
