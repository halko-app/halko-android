// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TouchReorderTest {
    private val silent = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }
    private val orders = mutableListOf<String>()
    private val saving = mutableListOf<kotlinx.coroutines.CompletableJob>()

    private fun rows(keys: String) = keys.map { ReorderEntry(it.toString(), it.toString(), null, hidden = false) }

    private fun TestScope.reorder(keys: String) = TouchReorder(LazyListState(), silent, this) { order ->
        orders += order.joinToString("")
        Job().also(saving::add)
    }.apply { saved = rows(keys) }

    private fun TouchReorder.order() = shown.joinToString("") { it.key }

    private fun TouchReorder.lands(keys: String) {
        saved = rows(keys)
        savedChanged()
    }

    private fun TouchReorder.dragged(key: String, delta: Int) {
        lift(key)
        showMoved(delta)
        release(key)
    }

    /** Every save has ended, and time has passed. */
    private fun TestScope.saved() {
        saving.forEach { it.complete() }
        advanceUntilIdle()
    }

    @Test
    fun `one drag saves the order on screen once, and shows it until it lands`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        assertEquals(listOf("BCDA"), orders)
        assertEquals("BCDA", list.order())
        list.lands("BCDA")
        saved()
        assertEquals("BCDA", list.order())
    }

    @Test
    fun `quick drags save the order on screen each time, and an earlier one landing doesn't show`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.dragged("B", 1)
        assertEquals(listOf("BCDA", "CBDA"), orders)
        list.lands("BCDA")
        assertEquals("CBDA", list.order())
        list.lands("CBDA")
        saved()
        assertEquals("CBDA", list.order())
    }

    @Test
    fun `an order that can't be saved goes from the screen`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        assertEquals("BCDA", list.order())
        saved()
        assertEquals("ABCD", list.order())
    }

    @Test
    fun `an order that is only partly saved goes from the screen`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lands("BACD")
        saved()
        assertEquals("BACD", list.order())
    }

    @Test
    fun `lifting a row and putting it back saves nothing, though an earlier drag lands meanwhile`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lift("B")
        list.lands("BCDA")
        saved()
        list.release("B")
        assertEquals(listOf("BCDA"), orders)
        assertEquals("BCDA", list.order())
        list.lands("ABCD")
        assertEquals("ABCD", list.order())
    }

    @Test
    fun `putting a row back keeps an earlier drag on screen until it lands`() = runTest {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lift("B")
        list.release("B")
        assertEquals("BCDA", list.order())
        saved()
        assertEquals("ABCD", list.order())
    }

    @Test
    fun `rows that go or come during a drag do so on screen`() = runTest {
        val list = reorder("ABCD")
        list.lift("D")
        list.showMoved(-1)
        list.lands("BCDE")
        assertEquals("BDCE", list.order())
        list.release("D")
        assertEquals(listOf("BDCE"), orders)
        saved()
    }

    @Test
    fun `a row that goes while it is lifted saves nothing`() = runTest {
        val list = reorder("ABCD")
        list.lift("D")
        list.showMoved(-1)
        list.lands("ABC")
        list.release("D")
        assertEquals(emptyList<String>(), orders)
        assertEquals("ABC", list.order())
    }

    @Test
    fun `a switch shows at once on a list whose order is being saved`() = runTest {
        val list = reorder("AB")
        list.dragged("A", 1)
        list.saved = list.saved.map { it.copy(hidden = it.key == "A") }
        list.savedChanged()
        assertEquals(listOf("B" to false, "A" to true), list.shown.map { it.key to it.hidden })
        saved()
    }

    @Test
    fun `a second finger doesn't take over`() = runTest {
        val list = reorder("ABCD")
        list.lift("A")
        list.showMoved(1)
        list.lift("D")
        assertEquals("A", list.dragging)
        list.release("D")
        list.release("A")
        assertEquals(listOf("BACD"), orders)
        saved()
    }

    @Test
    fun `a screen reader's moves add up before the first is saved`() = runTest {
        val list = reorder("ABCD")
        list.nudge("A", 1)
        list.nudge("A", 1)
        list.nudge("D", 1)
        assertEquals(listOf("BACD", "BCAD"), orders)
        saved()
    }
}
