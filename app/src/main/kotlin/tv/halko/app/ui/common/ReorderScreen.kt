// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import tv.halko.app.isTelevision
import tv.halko.app.ui.theme.ListItem as TvListItem
import tv.halko.app.ui.theme.LocalListRowFocused
import tv.halko.app.ui.theme.listRowSecondary

/** One line in a show/hide and reorder list. */
data class ReorderEntry(
    val key: String,
    val name: String,
    val detail: String?,
    val hidden: Boolean,
    /** A logo shown before the name (streaming services). */
    val image: String? = null,
    /** The service a row comes from (online lists), shown as its logo before the name. */
    val logo: Integration? = null,
    /** Always shown: it can be moved but not hidden (the phone's list). */
    val fixed: Boolean = false,
)

/**
 * Show / hide and reorder, for channel groups, Discover's services and home screen rows.
 *
 * On a TV, OK picks a row up, up and down move it, OK puts it down and Back puts it back where it was. Phones get
 * [TouchReorderScreen], made for fingers.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReorderScreen(
    title: String,
    description: String,
    entries: List<ReorderEntry>,
    onToggle: (ReorderEntry) -> Unit,
    /** Moves a row (TV). */
    onMove: (ReorderEntry, Int) -> Unit = { _, _ -> },
    /** Saves the rows' order, given by key (phone). */
    onOrder: (List<String>) -> kotlinx.coroutines.Job? = { null },
    /** False for lists that only reorder (server priority): no Show / Hide. */
    showToggle: Boolean = true,
    /** The phone's back arrow. */
    onBack: (() -> Unit)? = null,
    /** The key of a row to start with already picked up (from a card's menu), or null. */
    initiallyCarried: String? = null,
    /** Given for a list with a default order: a last row puts it back, on a second press. */
    onReset: (() -> Unit)? = null,
) {
    if (!LocalContext.current.isTelevision()) {
        TouchReorderScreen(title, description, entries, onToggle, onOrder, showToggle, onBack, highlight = initiallyCarried, onReset = onReset)
        return
    }
    val first = remember { FocusRequester() }
    val list = rememberLazyListState()
    val current by rememberUpdatedState(entries)
    // The row being moved with the remote, and where it came from.
    var carry by remember { mutableStateOf<ReorderMoves.Carry?>(null) }
    val start = remember { FocusRequester() }
    var started by remember { mutableStateOf(false) }
    // The row just moved, followed so it doesn't slide off screen with the remote's focus on it.
    var moved by remember { mutableStateOf<Pair<String, Int>?>(null) }

    fun move(entry: ReorderEntry, delta: Int) {
        if (delta == 0) return
        moved = entry.key to delta
        onMove(entry, delta)
    }

    BackHandler(enabled = carry != null) {
        val c = carry ?: return@BackHandler
        current.firstOrNull { it.key == c.key }?.let { move(it, ReorderMoves.cancel(current, c)) }
        carry = null
    }

    LaunchedEffect(entries) {
        val (key, direction) = moved ?: return@LaunchedEffect
        val row = entries.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.plus(1) ?: return@LaunchedEffect // after the heading
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == row }
        val step = (item?.size ?: info.visibleItemsInfo.firstOrNull { it.index > 0 }?.size ?: 0).toFloat()
        when {
            item == null -> list.animateScrollToItem((row - 1).coerceAtLeast(0))
            direction > 0 && item.offset + item.size * 2 > info.viewportEndOffset -> list.animateScrollBy(step)
            direction < 0 && item.offset - item.size < info.viewportStartOffset -> list.animateScrollBy(-step)
        }
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 900.dp), state = list, contentPadding = PaddingValues(32.dp)) {
        item {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (showToggle) "Press OK on a row to move it. Hold OK to show or hide it." else "Press OK on a row to move it.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
        }
        itemsIndexed(entries, key = { _, e -> e.key }) { index, entry ->
            val carried = carry?.key == entry.key
            val latest by rememberUpdatedState(entry)
            val rowModifier = Modifier
                .then(if (entry.key == initiallyCarried) Modifier.focusRequester(start) else if (index == 0) Modifier.focusRequester(first) else Modifier)
                .onPreviewKeyEvent { e ->
                    if (!carried) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionUp, Key.DirectionDown -> {
                            if (e.type == KeyEventType.KeyDown) {
                                move(latest, ReorderMoves.step(current, latest.key, if (e.key == Key.DirectionUp) -1 else 1))
                            }
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight -> true // stay on the row while it's carried
                        else -> false
                    }
                }
            val picture = reorderPicture(entry)
            // The shared list row: the theme's focus fill, gold text and bar; a carried row is the chosen tint.
            TvListItem(
                selected = carried,
                onClick = { carry = if (carried) null else ReorderMoves.pickUp(current, entry.key) },
                // Hold OK to show or hide: a button at the end of the line can't be reached with a remote.
                onLongClick = if (showToggle && !carried) ({ onToggle(latest) }) else null,
                modifier = rowModifier,
                headlineContent = { Text(entry.name) },
                leadingContent = if (carried) {
                    { Icon(Icons.Rounded.SwapVert, contentDescription = null) }
                } else {
                    picture?.let { p -> { p() } }
                },
                supportingContent = {
                    Text(
                        if (carried) {
                            "Moving: up and down to move, OK to put it here, Back to cancel"
                        } else {
                            listOfNotNull(if (!showToggle) null else if (entry.hidden) "Hidden" else "Shown", entry.detail).joinToString(" · ")
                        },
                        color = listRowSecondary(LocalListRowFocused.current),
                    )
                },
            )
            HorizontalDivider()
        }
        if (onReset != null) item(key = "reorder:reset") { TvResetOrderRow(onReset) }
    }
    // Again when the row to pick up arrives late (online lists and smart lists load after the built-in rows).
    val carriedArrived = initiallyCarried != null && entries.any { it.key == initiallyCarried }
    LaunchedEffect(entries.isNotEmpty(), carriedArrived) {
        if (entries.isEmpty()) return@LaunchedEffect
        val index = if (initiallyCarried != null && !started) entries.indexOfFirst { it.key == initiallyCarried } else -1
        if (index >= 0) {
            started = true
            // Show the row, then pick it up and put focus on it, as if the viewer had pressed OK on it here.
            list.scrollToItem((index + 1).coerceAtLeast(0))
            carry = ReorderMoves.pickUp(entries, initiallyCarried!!)
            runCatching { start.requestFocus() }
        } else {
            runCatching { first.requestFocus() }
        }
    }
}

/** Puts the default order back; the first press asks for a second, and moving away forgets it. */
@Composable
internal fun ResetOrderRow(onReset: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier
            .onFocusChanged { if (!it.hasFocus) armed = false }
            .clickable {
                if (armed) onReset()
                armed = !armed
            },
        headlineContent = { Text("Reset to the default order") },
        supportingContent = { Text(if (armed) "Press again to reset" else "Puts back the default choices and their order") },
    )
}

/** [ResetOrderRow] on the TV, on the shared list row. */
@Composable
private fun TvResetOrderRow(onReset: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    TvListItem(
        selected = false,
        onClick = {
            if (armed) onReset()
            armed = !armed
        },
        modifier = Modifier.onFocusChanged { if (!it.hasFocus) armed = false },
        headlineContent = { Text("Reset to the default order") },
        supportingContent = {
            Text(
                if (armed) "Press again to reset" else "Puts back the default choices and their order",
                color = listRowSecondary(LocalListRowFocused.current),
            )
        },
    )
}

/** A row's logo or picture, dimmed while it's hidden; null when it has neither. */
internal fun reorderPicture(entry: ReorderEntry): (@Composable () -> Unit)? = when {
    entry.logo != null -> {
        { IntegrationLogo(entry.logo, size = 40.dp, modifier = Modifier.alpha(if (entry.hidden) 0.45f else 1f)) }
    }
    entry.image != null -> {
        {
            coil3.compose.AsyncImage(
                model = entry.image,
                contentDescription = null,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .alpha(if (entry.hidden) 0.45f else 1f),
            )
        }
    }
    else -> null
}
