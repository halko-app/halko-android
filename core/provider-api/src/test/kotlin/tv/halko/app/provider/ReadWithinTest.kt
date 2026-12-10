// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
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
        var stopped = false
        val read: suspend () -> Int = {
            try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
        assertNull(scope.readWithin(50, read))
        assertEquals(false, stopped)
    }
}
