// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class ReadWithinTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun anAnswerInTimeIsGiven() = runBlocking {
        assertEquals(7, scope.readWithin(10_000) { 7 })
    }

    @Test
    fun aFailureGivesNothingAndLeavesTheScopeWorking() = runBlocking {
        assertNull(scope.readWithin<Int>(10_000) { throw IOException("down") })
        assertEquals(7, scope.readWithin(10_000) { 7 })
    }

    @Test
    fun aReadThatDoesNotAnswerIsNotWaitedForOrStopped() = runBlocking {
        val reader = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var started = false
        var stopped = false
        val read: suspend () -> Int = {
            try {
                started = true
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
        try {
            assertNull(reader.readWithin(50, read))
            assertEquals(true, started)
            assertEquals(false, stopped)
        } finally {
            reader.coroutineContext.job.cancelAndJoin()
        }
        assertEquals(true, stopped)
    }
}
