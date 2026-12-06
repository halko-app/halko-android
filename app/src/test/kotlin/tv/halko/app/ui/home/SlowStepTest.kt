// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package tv.halko.app.ui.home

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SlowStepTest {

    @Test
    fun aQuickStepReturnsItsResultAndNobodyIsToldLater() = runTest {
        var late = 0
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) { late++ }
        assertEquals(listOf("a"), step.get { delay(500); listOf("a") })
        advanceUntilIdle()
        assertEquals(0, late)
    }

    @Test
    fun aSlowStepIsLeftBehindThenReportsWhenItArrives() = runTest {
        var late = 0
        var started = 0
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) { late++ }
        val slow: suspend () -> List<String> = { started++; delay(60_000); listOf("a") }

        val first = step.get(slow)
        assertEquals(emptyList<String>(), first)
        assertEquals(3_000, testScheduler.currentTime)
        assertEquals(0, late)

        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(1, late)

        // The next ask picks the finished result up without starting the work again.
        assertEquals(listOf("a"), step.get(slow))
        assertEquals(1, started)
        advanceUntilIdle()
        assertEquals(1, late)
    }

    @Test
    fun aCallerThatComesBackJoinsTheWorkUnderWay() = runTest {
        var started = 0
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) {}
        val slow: suspend () -> List<String> = { started++; delay(60_000); listOf("a") }
        // The first caller is cancelled part way, as when a screen reloads; the work carries on.
        val firstCall = async { step.get(slow) }
        advanceTimeBy(1_000)
        firstCall.cancel()
        assertEquals(emptyList<String>(), step.get(slow))
        assertEquals(1, started)
    }

    @Test
    fun aFailingStepGivesTheFallbackAndIsTriedAgainNextTime() = runTest {
        var late = 0
        var started = 0
        val step = SlowStep(backgroundScope, 3_000, listOf("none")) { late++ }
        assertEquals(listOf("none"), step.get { started++; throw java.io.IOException("down") })
        assertEquals(listOf("a"), step.get { started++; listOf("a") })
        assertEquals(2, started)
        advanceUntilIdle()
        assertEquals(0, late)
    }
}
