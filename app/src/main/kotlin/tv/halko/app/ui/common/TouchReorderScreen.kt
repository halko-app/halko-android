// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.sign

/**
 * The phone's reorder list: drag a row by its handle straight away, or press and hold anywhere on it
 * to lift it. The new order shows while dragging and is saved once, on release. Screen readers get Move up and Move
 * down as actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TouchReorderScreen(
    title: String,
    description: String,
    entries: List<ReorderEntry>,
    onToggle: (ReorderEntry) -> Unit,
    onMove: (ReorderEntry, Int) -> Unit,
    showToggle: Boolean,
    onBack: (() -> Unit)?,
    /** A row to scroll into view when the page opens (from a row's menu on Home). */
    highlight: String? = null,
    onReset: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val list = rememberLazyListState()
    LaunchedEffect(highlight, entries.any { it.key == highlight }) {
        val at = entries.indexOfFirst { it.key == highlight }
        // After the page's own heading.
        if (at >= 0) list.scrollToItem(at + 1)
    }
    val saved by rememberUpdatedState(entries)
    // The order shown while a row is dragged, kept after release until the saved order arrives.
    var preview by remember { mutableStateOf<List<ReorderEntry>?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    // The finger's movement since the lift. Unlike the offset, passing a row doesn't change it.
    var travel by remember { mutableFloatStateOf(0f) }
    val shown = preview ?: entries

    LaunchedEffect(entries) { if (dragging == null) preview = null }

    fun lift(key: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        preview = saved
        dragging = key
        offset = 0f
        travel = 0f
    }

    /** Moves the lifted row past each neighbour it's now more than half over. */
    fun settle() {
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

    // A row held near the top or bottom edge scrolls the list along.
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val speed = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(dragging) {
        val key = dragging ?: return@LaunchedEffect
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

    // The shell has already made room for the system bars.
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "reorder:about") {
                Text(
                    "$description Drag a row by its handle, or press and hold it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(shown, key = { it.key }) { entry ->
                val lifted = dragging == entry.key
                val latest by rememberUpdatedState(entry)
                Surface(
                    shadowElevation = if (lifted) 8.dp else 0.dp,
                    modifier = Modifier
                        .then(if (lifted) Modifier else Modifier.animateItem())
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) offset else 0f
                            scaleX = if (lifted) 1.02f else 1f
                            scaleY = if (lifted) 1.02f else 1f
                        }
                        .pointerInput(entry.key) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { lift(latest.key) },
                                onDrag = { change, amount -> drag(change, amount.y) },
                                onDragEnd = { release(entry.key) },
                                onDragCancel = { release(entry.key) },
                            )
                        }
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("Move up") { onMove(latest, ReorderMoves.step(saved, latest.key, -1)); true },
                                CustomAccessibilityAction("Move down") { onMove(latest, ReorderMoves.step(saved, latest.key, 1)); true },
                            )
                        },
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(
                            containerColor = if (lifted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        ),
                        leadingContent = reorderPicture(entry),
                        headlineContent = { Text(entry.name, modifier = Modifier.alpha(if (entry.hidden) 0.6f else 1f)) },
                        supportingContent = listOfNotNull(if (showToggle && entry.hidden) "Hidden" else null, entry.detail)
                            .takeIf { it.isNotEmpty() }?.let { lines -> { Text(lines.joinToString(" · ")) } },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (showToggle) Switch(checked = !entry.hidden, onCheckedChange = { onToggle(latest) })
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .pointerInput(entry.key) {
                                            detectDragGestures(
                                                onDragStart = { lift(latest.key) },
                                                onDrag = { change, amount -> drag(change, amount.y) },
                                                onDragEnd = { release(entry.key) },
                                                onDragCancel = { release(entry.key) },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.DragHandle, contentDescription = "Drag to move") }
                            }
                        },
                    )
                }
                HorizontalDivider()
            }
            if (onReset != null) item(key = "reorder:reset") { ResetOrderRow(onReset) }
        }
    }
}
