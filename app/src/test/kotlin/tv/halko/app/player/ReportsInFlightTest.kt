// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A session's stop goes to the server after the progress reports already on their way, so the stop is the last word. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportsInFlightTest {
    @Test
    fun `the stop waits for a report still on its way`() = runTest {
        val reports = ReportsInFlight()
        val heard = mutableListOf<String>()
        val answer = CompletableDeferred<Unit>()
        reports.track(launch { answer.await(); heard += "paused" })
        launch { reports.settle(); heard += "stopped" }
        runCurrent()
        assertEquals(emptyList<String>(), heard)

        answer.complete(Unit)
        runCurrent()
        assertEquals(listOf("paused", "stopped"), heard)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `a report that never answers holds the stop back only for a while`() = runTest {
        val reports = ReportsInFlight(waitMs = 3_000)
        val stuck = launch { delay(60_000) }
        reports.track(stuck)
        reports.settle()
        assertEquals(3_000L, currentTime)
        stuck.cancel()
    }

    @Test
    fun `with nothing on its way the stop goes at once`() = runTest {
        val reports = ReportsInFlight()
        reports.track(launch { })
        advanceUntilIdle()
        reports.settle()
        assertEquals(0L, currentTime)
    }
}
