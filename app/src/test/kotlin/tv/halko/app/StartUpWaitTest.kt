// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartUpWaitTest {

    @Test
    fun returnsAsSoonAsStartUpHasFinished() = runTest {
        val started = CompletableDeferred<Unit>()
        val waiting = async { awaitStartUp(started, timeoutMs = 5_000) }
        advanceTimeBy(300)
        started.complete(Unit)
        runCurrent()
        assertTrue(waiting.await())
        assertEquals(300, testScheduler.currentTime)
    }

    @Test
    fun givesUpAfterTheTimeoutSoABrokenStoreCannotHangStartUp() = runTest {
        val never = CompletableDeferred<Unit>()
        assertFalse(awaitStartUp(never, timeoutMs = 5_000))
        assertEquals(5_000, testScheduler.currentTime)
    }
}
