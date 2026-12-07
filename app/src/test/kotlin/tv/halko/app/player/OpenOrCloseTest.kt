// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OpenOrCloseTest {
    @Test
    fun `a start that is called off closes what it opened`() = runTest {
        val answer = CompletableDeferred<String>()
        val closed = mutableListOf<String>()
        val job = launch { openOrClose<String>(open = { answer.await() }, close = { closed.add(it) }) }
        runCurrent()
        job.cancel()
        answer.complete("session")
        job.join()
        assertEquals(listOf("session"), closed)
    }

    @Test
    fun `a start that finishes keeps what it opened`() = runTest {
        val closed = mutableListOf<String>()
        val opened = openOrClose<String>(open = { "session" }, close = { closed.add(it) })
        assertEquals("session", opened)
        assertTrue(closed.isEmpty())
    }
}
