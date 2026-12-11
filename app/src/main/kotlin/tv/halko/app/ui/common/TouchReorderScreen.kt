// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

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
    onOrder: (List<String>) -> kotlinx.coroutines.Job?,
    showToggle: Boolean,
    onBack: (() -> Unit)?,
    /** A row to scroll into view when the page opens (from a row's menu on Home). */
    highlight: String? = null,
    onReset: (() -> Unit)? = null,
) {
    val list = rememberLazyListState()
    LaunchedEffect(highlight, entries.any { it.key == highlight }) {
        val at = entries.indexOfFirst { it.key == highlight }
        // After the page's own heading.
        if (at >= 0) list.scrollToItem(at + 1)
    }
    val reorder = rememberTouchReorder(list, entries, onOrder)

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
            items(reorder.shown, key = { it.key }) { entry ->
                val lifted = reorder.dragging == entry.key
                val latest by rememberUpdatedState(entry)
                Surface(
                    shadowElevation = if (lifted) 8.dp else 0.dp,
                    modifier = Modifier
                        .then(if (lifted) Modifier else Modifier.animateItem())
                        .touchReorderLift(reorder, entry.key)
                        .touchReorderHold(reorder, entry.key)
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("Move up") { reorder.nudge(latest.key, -1); true },
                                CustomAccessibilityAction("Move down") { reorder.nudge(latest.key, 1); true },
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
                                if (showToggle && !entry.fixed) {
                                    // Named, so a screen reader says what it shows rather than only "switch, on".
                                    Switch(
                                        checked = !entry.hidden,
                                        onCheckedChange = { onToggle(latest) },
                                        modifier = Modifier.semantics { contentDescription = "Show ${entry.name}" },
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .touchReorderHandle(reorder, entry.key),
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
