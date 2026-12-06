// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import kotlin.math.abs
import kotlin.math.withSign

/** The arithmetic behind picking a row up and moving it (remote) or dragging it (touch) in [ReorderScreen]. */
object ReorderMoves {
    /** A row being moved, and the place it was picked up from. */
    data class Carry(val key: String, val from: Int)

    fun pickUp(entries: List<ReorderEntry>, key: String): Carry? =
        entries.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { Carry(key, it) }

    /** The move for one press of up (negative [direction]) or down: one place, or none at either end. */
    fun step(entries: List<ReorderEntry>, key: String, direction: Int): Int {
        val at = entries.indexOfFirst { it.key == key }
        if (at < 0) return 0
        return (at + direction.coerceIn(-1, 1)).coerceIn(0, entries.lastIndex) - at
    }

    /** The move that puts a carried row back where it was picked up. */
    fun cancel(entries: List<ReorderEntry>, carry: Carry): Int {
        val at = entries.indexOfFirst { it.key == carry.key }
        return if (at < 0) 0 else carry.from.coerceAtMost(entries.lastIndex) - at
    }

    /** [entries] with row [key] moved [delta] places, stopping at either end: what a drag shows before it's dropped. */
    fun moved(entries: List<ReorderEntry>, key: String, delta: Int): List<ReorderEntry> {
        val from = entries.indexOfFirst { it.key == key }
        if (from < 0) return entries
        val to = (from + delta).coerceIn(0, entries.lastIndex)
        if (to == from) return entries
        return entries.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The one move to save when row [key] is dropped where [preview] shows it. */
    fun drop(entries: List<ReorderEntry>, preview: List<ReorderEntry>, key: String): Int {
        val from = entries.indexOfFirst { it.key == key }
        val to = preview.indexOfFirst { it.key == key }
        return if (from < 0 || to < 0) 0 else to - from
    }

    /**
     * Which way a lifted row scrolls the list: -1 up, 1 down, 0 not at all. It needs to be within [edge] of that end
     * and [travel], the finger's movement since the lift, has to point there.
     */
    fun edgeScroll(top: Float, bottom: Float, travel: Float, viewportStart: Float, viewportEnd: Float, edge: Float): Int =
        when {
            travel < 0 && top < viewportStart + edge -> -1
            travel > 0 && bottom > viewportEnd - edge -> 1
            else -> 0
        }

    /**
     * How far a dragged row's place shifts once it's over half of the next row: that row's height, signed like
     * [offset], or nothing yet. Rows differ in height, so it's the passed row that counts.
     */
    fun pass(offset: Float, nextRowHeight: Float): Float =
        if (nextRowHeight <= 0f || abs(offset) <= nextRowHeight / 2) 0f else nextRowHeight.withSign(offset)
}
