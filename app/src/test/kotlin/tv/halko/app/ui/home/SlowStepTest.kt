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
        assertEquals(listOf("a"), step.get("Den") { delay(500); listOf("a") })
        advanceUntilIdle()
        assertEquals(0, late)
    }

    @Test
    fun aSlowStepIsLeftBehindThenReportsWhenItArrives() = runTest {
        var late = 0
        var started = 0
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) { late++ }
        val slow: suspend () -> List<String> = { started++; delay(60_000); listOf("a") }

        val first = step.get("Den", slow)
        assertEquals(emptyList<String>(), first)
        assertEquals(3_000, testScheduler.currentTime)
        assertEquals(0, late)

        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(1, late)

        // The next ask picks the finished result up without starting the work again.
        assertEquals(listOf("a"), step.get("Den", slow))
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
        val firstCall = async { step.get("Den", slow) }
        advanceTimeBy(1_000)
        firstCall.cancel()
        assertEquals(emptyList<String>(), step.get("Den", slow))
        assertEquals(1, started)
    }

    @Test
    fun workStartedForOtherInputsIsNotJoined() = runTest {
        var late = 0
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) { late++ }
        // A profile switch while the first profile's step is still running: the new profile must get its own result.
        val firstCall = async { step.get("Den") { delay(60_000); listOf("den") } }
        advanceTimeBy(1_000)
        firstCall.cancel()
        assertEquals(emptyList<String>(), step.get("Kids") { delay(60_000); listOf("kids") })
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(1, late)
        assertEquals(listOf("kids"), step.get("Kids") { listOf("again") })
    }

    @Test
    fun aResultWaitingFromOtherInputsIsNotReturned() = runTest {
        val step = SlowStep(backgroundScope, 3_000, emptyList<String>()) {}
        assertEquals(emptyList<String>(), step.get("Den") { delay(60_000); listOf("den") })
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(listOf("kids"), step.get("Kids") { listOf("kids") })
    }

    @Test
    fun aCallerWhoseWorkIsReplacedGetsTheFallback() = runTest {
        val step = SlowStep(backgroundScope, 3_000, listOf("none")) {}
        val firstCall = async { step.get("Den") { delay(60_000); listOf("den") } }
        advanceTimeBy(1_000)
        step.get("Kids") { listOf("kids") }
        assertEquals(listOf("none"), firstCall.await())
    }

    @Test
    fun aFailingStepGivesTheFallbackAndIsTriedAgainNextTime() = runTest {
        var late = 0
        var started = 0
        val step = SlowStep(backgroundScope, 3_000, listOf("none")) { late++ }
        assertEquals(listOf("none"), step.get("Den") { started++; throw java.io.IOException("down") })
        assertEquals(listOf("a"), step.get("Den") { started++; listOf("a") })
        assertEquals(2, started)
        advanceUntilIdle()
        assertEquals(0, late)
    }
}
