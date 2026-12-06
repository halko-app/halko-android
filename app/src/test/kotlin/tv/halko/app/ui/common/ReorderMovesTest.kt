// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReorderMovesTest {
    private fun entries(vararg keys: String) = keys.map { ReorderEntry(it, it, null, hidden = false) }

    @Test
    fun `a carried row steps one place and stops at either end`() {
        val list = entries("a", "b", "c")
        assertEquals(1, ReorderMoves.step(list, "a", 1))
        assertEquals(0, ReorderMoves.step(list, "a", -1))
        assertEquals(0, ReorderMoves.step(list, "c", 1))
        assertEquals(-1, ReorderMoves.step(list, "c", -1))
        assertEquals(0, ReorderMoves.step(list, "gone", 1))
    }

    @Test
    fun `cancelling moves the row back to where it was picked up`() {
        val carry = ReorderMoves.pickUp(entries("a", "b", "c"), "a")!!
        assertEquals(0, carry.from)
        assertEquals(-2, ReorderMoves.cancel(entries("b", "c", "a"), carry))
        assertEquals(0, ReorderMoves.cancel(entries("a", "b", "c"), carry))
        assertNull(ReorderMoves.pickUp(entries("a"), "z"))
    }

    @Test
    fun `a drag moves a row once it passes half of the next row`() {
        assertEquals(0f, ReorderMoves.pass(offset = 40f, nextRowHeight = 100f))
        assertEquals(100f, ReorderMoves.pass(offset = 51f, nextRowHeight = 100f))
        assertEquals(-100f, ReorderMoves.pass(offset = -70f, nextRowHeight = 100f))
        assertEquals(0f, ReorderMoves.pass(offset = 500f, nextRowHeight = 0f))
    }

    @Test
    fun `passing a taller row takes that row's height off the drag, so the lifted row stays under the finger`() {
        val offset = 130f
        assertEquals(240f, ReorderMoves.pass(offset, nextRowHeight = 240f))
        // Past it, the row sits 110 above its new place and doesn't swap straight back.
        assertEquals(0f, ReorderMoves.pass(offset - 240f, nextRowHeight = 240f))
    }

    @Test
    fun `a row held at an edge scrolls the list the way the finger travelled, even after passing a row`() {
        fun direction(top: Float, travel: Float) =
            ReorderMoves.edgeScroll(top, top + 100f, travel, viewportStart = 0f, viewportEnd = 1000f, edge = 50f)
        assertEquals(-1, direction(top = 20f, travel = -400f))
        assertEquals(1, direction(top = 880f, travel = 400f))
        assertEquals(0, direction(top = 400f, travel = 400f))
        // Lifting a row that already sits at an edge doesn't scroll until it's dragged that way.
        assertEquals(0, direction(top = 20f, travel = 0f))
        assertEquals(0, direction(top = 880f, travel = -10f))
    }

    @Test
    fun `a dragged row is previewed in its new place, then moved once when dropped`() {
        val list = entries("a", "b", "c", "d")
        val preview = ReorderMoves.moved(ReorderMoves.moved(list, "a", 1), "a", 1)
        assertEquals(listOf("b", "c", "a", "d"), preview.map { it.key })
        assertEquals(2, ReorderMoves.drop(list, preview, "a"))
        assertEquals(0, ReorderMoves.drop(list, list, "a"))
        assertEquals(0, ReorderMoves.drop(list, preview, "gone"))
    }

    @Test
    fun `a preview never moves a row past either end`() {
        val list = entries("a", "b")
        assertEquals(listOf("a", "b"), ReorderMoves.moved(list, "a", -3).map { it.key })
        assertEquals(listOf("b", "a"), ReorderMoves.moved(list, "a", 9).map { it.key })
    }

}
