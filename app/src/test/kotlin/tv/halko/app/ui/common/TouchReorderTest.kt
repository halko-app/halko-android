// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.Assert.assertEquals
import org.junit.Test

class TouchReorderTest {
    private val silent = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }
    private val moves = mutableListOf<Pair<String, Int>>()

    private fun rows(keys: String) = keys.map { ReorderEntry(it.toString(), it.toString(), null, hidden = false) }

    private fun reorder(keys: String) = TouchReorder(LazyListState(), silent) { entry, delta -> moves += entry.key to delta }.apply { saved = rows(keys) }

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

    @Test
    fun `one drag is saved as one move, and shown until it lands`() {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        assertEquals(listOf("A" to 3), moves)
        assertEquals("BCDA", list.order())
        list.lands("BCDA")
        assertEquals("BCDA", list.order())
    }

    @Test
    fun `a second drag starts from what is on screen, not from the order still to be replaced`() {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lift("B")
        assertEquals("BCDA", list.order())
        list.showMoved(1)
        list.release("B")
        assertEquals(listOf("A" to 3, "B" to 1), moves)
        assertEquals("CBDA", list.order())
    }

    @Test
    fun `lifting a row and putting it back moves nothing, though the first move lands meanwhile`() {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lift("B")
        list.lands("BCDA")
        list.release("B")
        assertEquals(listOf("A" to 3), moves)
        assertEquals("BCDA", list.order())
    }

    @Test
    fun `putting a row back keeps the first move on screen until it lands`() {
        val list = reorder("ABCD")
        list.dragged("A", 3)
        list.lift("B")
        list.release("B")
        assertEquals("BCDA", list.order())
        list.lands("BCDA")
        assertEquals("BCDA", list.order())
        // Nothing is held on to once it has landed.
        list.lands("ABCD")
        assertEquals("ABCD", list.order())
    }

    @Test
    fun `a row that goes while another is dragged doesn't throw the move out`() {
        val list = reorder("ABCD")
        list.lift("D")
        list.showMoved(-1)
        list.lands("BCD")
        list.release("D")
        assertEquals(listOf("D" to -1), moves)
    }

    @Test
    fun `a second finger doesn't take over`() {
        val list = reorder("ABCD")
        list.lift("A")
        list.showMoved(1)
        list.lift("D")
        assertEquals("A", list.dragging)
        list.release("D")
        list.release("A")
        assertEquals(listOf("A" to 1), moves)
    }
}
