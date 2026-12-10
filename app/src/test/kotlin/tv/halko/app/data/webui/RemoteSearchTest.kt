// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteSearchTest {
    @Test
    fun `words reach the screen while Halko is showing`() = runTest(UnconfinedTestDispatcher()) {
        val search = RemoteSearch()
        val got = async(start = CoroutineStart.UNDISPATCHED) { search.words.first() }
        assertEquals(RemoteSearch.Sent.YES, search.send("  the night  manager "))
        assertEquals("the night manager", got.await())
    }

    @Test
    fun `nothing is kept for later when Halko isn't showing`() = runTest(UnconfinedTestDispatcher()) {
        val search = RemoteSearch()
        assertEquals(RemoteSearch.Sent.NOT_SHOWING, search.send("dune"))
        val got = mutableListOf<String>()
        val job = launch { search.words.collect { got += it } }
        assertEquals(emptyList<String>(), got)
        job.cancel()
    }

    @Test
    fun `empty words are refused`() = runTest(UnconfinedTestDispatcher()) {
        val search = RemoteSearch()
        val job = launch { search.words.collect { } }
        assertEquals(RemoteSearch.Sent.EMPTY, search.send("   "))
        assertEquals(RemoteSearch.Sent.EMPTY, search.send("\u0000\u0007"))
        job.cancel()
    }

    @Test
    fun `control characters go and long words are cut`() {
        assertEquals("a b", RemoteSearch.clean("a\u0000\nb"))
        assertEquals(RemoteSearch.MAX_LENGTH, RemoteSearch.clean("x".repeat(500)).length)
        // The cut never leaves half of a character that takes two (an emoji).
        assertEquals("x".repeat(RemoteSearch.MAX_LENGTH - 1), RemoteSearch.clean("x".repeat(RemoteSearch.MAX_LENGTH - 1) + "\uD83C\uDFAC"))
    }
}
