// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTestTest {
    @Test
    fun `quick downloads move on to larger ones and the fastest rate wins`() = runBlocking {
        val asked = ArrayList<Int>()
        // 0.5 MB in 400 ms is 10 Mbps; 1 MB in 500 ms is 16 Mbps; 3 MB in 2.4 s is 10 Mbps and long enough to stop.
        val times = mapOf(500_000 to 400L, 1_000_000 to 500L, 3_000_000 to 2_400L)
        assertEquals(16_000, SpeedTest.run { size -> asked += size; times.getValue(size) })
        assertEquals(SpeedTest.SIZES, asked)
    }

    @Test
    fun `a slow first download is reading enough`() = runBlocking {
        val asked = ArrayList<Int>()
        assertEquals(1_000, SpeedTest.run { size -> asked += size; 4_000L })
        assertEquals(listOf(500_000), asked)
    }

    @Test
    fun `a failure stops it, keeping what was measured`() = runBlocking {
        assertNull(SpeedTest.run { null })
        assertEquals(10_000, SpeedTest.run { size -> if (size == 500_000) 400L else null })
    }

    @Test
    fun `only the home network counts as local`() {
        for (h in listOf("192.168.1.20", "localhost", "media-box.local", "[fd12::1]", "::1")) {
            assertTrue(h, SpeedTest.isLocal(h))
        }
        for (h in listOf("203.0.113.9", "media.example.com", "fdserver.example.com")) {
            assertFalse(h, SpeedTest.isLocal(h))
        }
    }
}
