// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.sign

/**
 * Dragging rows of a touch list into a new order: lift a row, move it past its neighbours, let go to save the one move.
 * The new order shows while dragging ([shown]) and is kept after release until the saved order arrives. Each row's
 * lazy-list key must be its entry's key. Made with [rememberTouchReorder].
 */
@Stable
class TouchReorder internal constructor(
    private val list: LazyListState,
    private val haptics: HapticFeedback,
    private val onMove: (ReorderEntry, Int) -> Unit,
) {
    /** The saved order. State, so a list that arrives after the page opens is drawn. */
    internal var saved by mutableStateOf<List<ReorderEntry>>(emptyList())
    private var preview by mutableStateOf<List<ReorderEntry>?>(null)

    /** The lifted row's key, while one is. */
    var dragging by mutableStateOf<String?>(null)
        private set

    /** How far the lifted row is drawn from its place. */
    var offset by mutableFloatStateOf(0f)
        private set

    // The finger's movement since the lift. Unlike the offset, passing a row doesn't change it.
    private var travel by mutableFloatStateOf(0f)

    /** The order to draw. */
    val shown: List<ReorderEntry> get() = preview ?: saved

    internal fun savedChanged() {
        if (dragging == null) preview = null
    }

    fun lift(key: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        preview = saved
        dragging = key
        offset = 0f
        travel = 0f
    }

    /** Moves the lifted row past each neighbour it's now more than half over. */
    internal fun settle() {
        val key = dragging ?: return
        val order = preview ?: return
        val delta = ReorderMoves.step(order, key, offset.sign.toInt())
        if (delta == 0) return
        val next = order[order.indexOfFirst { it.key == key } + delta].key
        val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == next }?.size?.toFloat() ?: return
        val shift = ReorderMoves.pass(offset, height)
        if (shift == 0f) return
        // Moving the top row on screen would otherwise scroll the list along with it.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        preview = ReorderMoves.moved(order, key, delta)
        offset -= shift
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun drag(change: PointerInputChange, y: Float) {
        change.consume()
        offset += y
        travel += y
        settle()
    }

    /**
     * Drops row [key] if it's the lifted one. A gesture detector also reports a cancel when its row is recycled by
     * scrolling, having lifted nothing, and that mustn't drop someone else's row.
     */
    fun release(key: String) {
        if (dragging != key) return
        val delta = ReorderMoves.drop(saved, preview ?: saved, key)
        dragging = null
        offset = 0f
        val entry = saved.firstOrNull { it.key == key }
        if (entry == null || delta == 0) preview = null else onMove(entry, delta)
    }

    /** Moves row [key] one place up (negative [direction]) or down at once: for screen readers' Move up and Move down. */
    fun nudge(key: String, direction: Int) {
        val entry = saved.firstOrNull { it.key == key } ?: return
        val delta = ReorderMoves.step(saved, key, direction)
        if (delta != 0) onMove(entry, delta)
    }

    internal suspend fun followEdges(edge: Float, speed: Float) {
        val key = dragging ?: return
        while (true) {
            withFrameNanos { }
            val info = list.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val top = item.offset + offset
            val direction = ReorderMoves.edgeScroll(
                top, top + item.size, travel, info.viewportStartOffset.toFloat(), info.viewportEndOffset.toFloat(), edge,
            )
            if (direction == 0) continue
            offset += list.scrollBy(direction * speed)
            settle()
        }
    }
}

/** A [TouchReorder] for [entries], drawn in [list]. [onMove] saves one row's move. */
@Composable
fun rememberTouchReorder(list: LazyListState, entries: List<ReorderEntry>, onMove: (ReorderEntry, Int) -> Unit): TouchReorder {
    val haptics = LocalHapticFeedback.current
    val move by rememberUpdatedState(onMove)
    val state = remember(list) { TouchReorder(list, haptics) { entry, delta -> move(entry, delta) } }
    state.saved = entries
    LaunchedEffect(entries) { state.savedChanged() }
    // A row held near the top or bottom edge scrolls the list along.
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val speed = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(state.dragging) { state.followEdges(edge, speed) }
    return state
}

/** Draws row [key] lifted while it's dragged: above the others, following the finger, a little larger. */
fun Modifier.touchReorderLift(state: TouchReorder, key: String): Modifier {
    val lifted = state.dragging == key
    return zIndex(if (lifted) 1f else 0f).graphicsLayer {
        translationY = if (state.dragging == key) state.offset else 0f
        val scale = if (state.dragging == key) 1.02f else 1f
        scaleX = scale
        scaleY = scale
    }
}

/** Press and hold row [key] (anywhere on this) to lift it, then drag. */
fun Modifier.touchReorderHold(state: TouchReorder, key: String): Modifier = pointerInput(state, key) {
    detectDragGesturesAfterLongPress(
        onDragStart = { state.lift(key) },
        onDrag = { change, amount -> state.drag(change, amount.y) },
        onDragEnd = { state.release(key) },
        onDragCancel = { state.release(key) },
    )
}

/** A handle that drags row [key] straight away. */
fun Modifier.touchReorderHandle(state: TouchReorder, key: String): Modifier = pointerInput(state, key) {
    detectDragGestures(
        onDragStart = { state.lift(key) },
        onDrag = { change, amount -> state.drag(change, amount.y) },
        onDragEnd = { state.release(key) },
        onDragCancel = { state.release(key) },
    )
}
