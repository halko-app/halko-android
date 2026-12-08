// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class TitleLookupTest {
    @Test
    fun `the title is asked for once, however many checks need it`() = runTest {
        var asked = 0
        val lookup = TitleLookup(this) { asked++; "Film" }
        assertEquals("Film", lookup.forChecks())
        assertEquals("Film", lookup.forChecks())
        assertEquals("Film", lookup.await())
        assertEquals(1, asked)
    }

    @Test
    fun `checks stop waiting for a server that doesn't answer, and the play goes on`() = runTest {
        val lookup = TitleLookup(this) { delay(30_000); "Film" }
        assertNull(lookup.forChecks())
        assertEquals(TitleLookup.CHECK_LIMIT_MS, currentTime)
        // A second check doesn't wait again.
        assertNull(lookup.forChecks())
        assertEquals(TitleLookup.CHECK_LIMIT_MS, currentTime)
        // The lookup itself carries on: a slow server's answer is still used.
        assertEquals("Film", lookup.await())
    }

    @Test
    fun `a failed lookup is no title`() = runTest {
        val lookup = TitleLookup<String>(this) { throw IOException("unreachable") }
        assertNull(lookup.forChecks())
        assertNull(lookup.await())
    }
}
