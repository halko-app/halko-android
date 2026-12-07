// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.provider.ProviderException
import java.io.IOException

class PollDropsTest {
    @Test
    fun `a dropped connection while the code is approved reads as not yet`() = runBlocking {
        val drops = PollDrops(limit = 3)
        assertNull(drops.poll { throw IOException("timeout") })
        assertNull(drops.poll { throw IOException("timeout") })
        assertEquals("done", drops.poll { "done" })
    }

    @Test
    fun `an answer resets the count`() = runBlocking {
        val drops = PollDrops(limit = 2)
        assertNull(drops.poll { throw IOException("timeout") })
        assertNull(drops.poll { null })
        assertNull(drops.poll { throw IOException("timeout") })
    }

    @Test
    fun `too many drops in a row end the sign-in`() = runBlocking {
        val drops = PollDrops(limit = 2)
        drops.poll { throw IOException("timeout") }
        try {
            drops.poll { throw IOException("timeout") }
            fail("expected the sign-in to end")
        } catch (e: IOException) {
            assertEquals("timeout", e.message)
        }
    }

    @Test
    fun `a refusal ends the sign-in at once`() = runBlocking {
        try {
            PollDrops(limit = 3).poll { throw ProviderException("The code expired.") }
            fail("expected the sign-in to end")
        } catch (e: ProviderException) {
            assertEquals("The code expired.", e.message)
        }
    }
}
