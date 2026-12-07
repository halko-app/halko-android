// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LatestOnlyTest {

    @Test
    fun `a slow earlier channel change cannot finish after a later one`() = runTest {
        val latest = LatestOnly(this)
        val played = mutableListOf<String>()
        // B's guide takes longer to read than C's; without cancelling, B would be set last.
        latest.launch { delay(500); played += "B" }
        latest.launch { delay(100); played += "C" }
        advanceUntilIdle()
        assertEquals(listOf("C"), played)
    }

    @Test
    fun `each change that is left to finish runs`() = runTest {
        val latest = LatestOnly(this)
        val played = mutableListOf<String>()
        latest.launch { delay(100); played += "A" }
        advanceUntilIdle()
        latest.launch { delay(100); played += "B" }
        advanceUntilIdle()
        assertEquals(listOf("A", "B"), played)
    }
}
