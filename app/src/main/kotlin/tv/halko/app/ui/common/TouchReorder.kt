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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.halko.app.data.inOrder

/**
 * Dragging rows of a touch list into a new order: lift a row, move it past its neighbours, let go to save the order.
 * The new order shows while dragging ([shown]) and is kept after release until the saved order arrives. Each row's
 * lazy-list key must be its entry's key. Made with [rememberTouchReorder].
 */
@Stable
class TouchReorder internal constructor(
    private val list: LazyListState,
    private val haptics: HapticFeedback,
    private val scope: CoroutineScope,
    private val onOrder: (List<String>) -> Job?,
) {
    /** The saved order. State, so a list that arrives after the page opens is drawn. */
    internal var saved by mutableStateOf<List<ReorderEntry>>(emptyList())

    // The order shown in place of the saved one, by key: what the rows say is always what's saved now.
    private var preview by mutableStateOf<List<String>?>(null)

    // The order on screen when the row was lifted.
    private var lifted: List<String> = emptyList()

    // Orders handed over to be saved whose outcome may not be in [saved] yet.
    private var saves = 0

    /** The lifted row's key, while one is. */
    var dragging by mutableStateOf<String?>(null)
        private set

    /** How far the lifted row is drawn from its place. */
    var offset by mutableFloatStateOf(0f)
        private set

    // The finger's movement since the lift. Unlike the offset, passing a row doesn't change it.
    private var travel by mutableFloatStateOf(0f)

    /** The order to draw. */
    val shown: List<ReorderEntry> get() = preview?.let { keys -> saved.inOrder(keys) { it.key } } ?: saved

    internal fun savedChanged() {
        // With quick drags an earlier order can arrive first, so the latest stays until it is the one saved.
        if (dragging == null && (saves == 0 || keys(saved) == preview)) preview = null
    }

    fun lift(key: String) {
        // A second finger on another row: one at a time.
        if (dragging?.let { held -> held in keys(shown) } == true) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        lifted = keys(shown)
        preview = lifted
        dragging = key
        offset = 0f
        travel = 0f
    }

    /** Moves the lifted row past each neighbour it's now more than half over. */
    internal fun settle() {
        val key = dragging ?: return
        val order = shown
        val delta = ReorderMoves.step(order, key, offset.sign.toInt())
        if (delta == 0) return
        val next = order[order.indexOfFirst { it.key == key } + delta].key
        val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == next }?.size?.toFloat() ?: return
        val shift = ReorderMoves.pass(offset, height)
        if (shift == 0f) return
        // Moving the top row on screen would otherwise scroll the list along with it.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        showMoved(delta)
        offset -= shift
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    /** Shows the lifted row [delta] places on. */
    internal fun showMoved(delta: Int) {
        preview = keys(ReorderMoves.moved(shown, dragging ?: return, delta))
    }

    fun drag(key: String, change: PointerInputChange, y: Float) {
        if (dragging != key) return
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
        dragging = null
        offset = 0f
        val order = keys(shown)
        when {
            // Rows may have come or gone meanwhile, so it's compared with how the list would look had it not been dragged.
            order != keys(saved.inOrder(lifted) { it.key }) -> save(order)
            saves > 0 -> preview = lifted
            else -> preview = null
        }
    }

    /** Moves row [key] one place up (negative [direction]) or down at once: for screen readers' Move up and Move down. */
    fun nudge(key: String, direction: Int) {
        val order = shown
        val delta = ReorderMoves.step(order, key, direction)
        if (delta != 0) save(keys(ReorderMoves.moved(order, key, delta)))
    }

    /**
     * Saves [order] and shows it meanwhile. The whole order rather than how far a row moved: that would be counted in
     * a list that may have changed, or that has rows this one doesn't show. What is saved is shown soon after in any
     * case, as not every order can be (a channel group stays within its playlist).
     */
    private fun save(order: List<String>) {
        preview = order
        saves++
        val saving = onOrder(order)
        scope.launch {
            saving?.join()
            delay(SETTLE_MS)
            saves--
            if (saves == 0 && dragging == null) preview = null
        }
    }

    private fun keys(order: List<ReorderEntry>) = order.map { it.key }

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

/** How long a saved order has to come back to the screen. */
private const val SETTLE_MS = 1_500L

/** A [TouchReorder] for [entries], drawn in [list]. [onOrder] saves the rows' new order, given by key. */
@Composable
fun rememberTouchReorder(list: LazyListState, entries: List<ReorderEntry>, onOrder: (List<String>) -> Job?): TouchReorder {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val order by rememberUpdatedState(onOrder)
    val state = remember(list) { TouchReorder(list, haptics, scope) { order(it) } }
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
        onDrag = { change, amount -> state.drag(key, change, amount.y) },
        onDragEnd = { state.release(key) },
        onDragCancel = { state.release(key) },
    )
}

/** A handle that drags row [key] straight away. */
fun Modifier.touchReorderHandle(state: TouchReorder, key: String): Modifier = pointerInput(state, key) {
    detectDragGestures(
        onDragStart = { state.lift(key) },
        onDrag = { change, amount -> state.drag(key, change, amount.y) },
        onDragEnd = { state.release(key) },
        onDragCancel = { state.release(key) },
    )
}
