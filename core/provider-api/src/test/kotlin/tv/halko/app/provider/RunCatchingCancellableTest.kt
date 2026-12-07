// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class RunCatchingCancellableTest {
    @Test fun `a value comes back`() = runBlocking {
        assertEquals(7, runCatchingCancellable { 7 }.getOrNull())
    }

    @Test fun `a failure becomes a result`() = runBlocking {
        val result = runCatchingCancellable<Int> { throw IOException("down") }
        assertTrue(result.isFailure)
        assertEquals("down", result.exceptionOrNull()?.message)
    }

    @Test fun `cancellation is not swallowed`() = runBlocking {
        try {
            runCatchingCancellable<Int> { throw CancellationException("stop") }
            fail("the cancellation should have been thrown")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
    }
}
