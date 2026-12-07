// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class BufferBudgetTest {
    private val mb = 1024L * 1024

    @Test fun `a 192 MB app gets a third of it`() {
        assertEquals(64 * mb.toInt(), readAheadBytes(192 * mb))
    }

    @Test fun `a tiny limit still gets the floor`() {
        assertEquals(32 * mb.toInt(), readAheadBytes(64 * mb))
    }

    @Test fun `a large heap is capped`() {
        assertEquals(128 * mb.toInt(), readAheadBytes(1024 * mb))
    }

    @Test fun `the edges of the range`() {
        // 96 MB is where a third reaches the floor; 384 MB is where it reaches the cap.
        assertEquals(32 * mb.toInt(), readAheadBytes(96 * mb))
        assertEquals(128 * mb.toInt(), readAheadBytes(384 * mb))
        assertEquals(128 * mb.toInt() - 1, readAheadBytes(384 * mb - 3))
    }
}
