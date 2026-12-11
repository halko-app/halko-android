// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import tv.halko.app.ui.theme.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import tv.halko.app.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.iptv.GroupEntry
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.data.iptv.Reminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class GroupsViewModel(private val manager: IptvManager) : ViewModel() {
    private val _groups = MutableStateFlow<List<GroupEntry>>(emptyList())
    val groups: StateFlow<List<GroupEntry>> = _groups.asStateFlow()
    private val names = manager.playlists

    init {
        viewModelScope.launch {
            manager.revision.collectLatest { _groups.value = withContext(Dispatchers.IO) { manager.groupEntries() } }
        }
    }

    fun playlistName(entry: GroupEntry): String? =
        names.value.takeIf { it.size > 1 }?.firstOrNull { it.id == entry.group.playlist }?.let { tv.halko.app.ui.sources.shownName(it) }

    fun toggle(entry: GroupEntry) {
        viewModelScope.launch(Dispatchers.IO) { manager.setGroupHidden(entry.group.playlist, entry.group.id, !entry.hidden) }
    }

    fun move(entry: GroupEntry, delta: Int) {
        viewModelScope.launch(Dispatchers.IO) { manager.moveGroup(entry.group.playlist, entry.group.id, delta) }
    }

    // One at a time, so the last order asked for is the one kept.
    private val ordering = Mutex()

    /** Puts each playlist's groups in the order they have in [entries]. */
    fun order(entries: List<GroupEntry>): Job = viewModelScope.launch {
        ordering.withLock { withContext(Dispatchers.IO) { manager.orderGroups(entries.map { it.group }) } }
    }
}

/** Settings › Live TV & guide › Channel groups: show/hide and reorder (TV and phone). */
@Composable
fun GroupsScreen(
    groups: List<GroupEntry>,
    playlistName: (GroupEntry) -> String?,
    onToggle: (GroupEntry) -> Unit,
    onMove: (GroupEntry, Int) -> Unit = { _, _ -> },
    onOrder: (List<GroupEntry>) -> Job? = { null },
    onBack: (() -> Unit)? = null,
) {
    val byKey = groups.associateBy { "${it.group.playlist.value}/${it.group.id}" }
    tv.halko.app.ui.common.ReorderScreen(
        title = "Channel groups",
        description = "Hidden groups disappear from the guide and from All channels. Favourites are unaffected.",
        entries = groups.map { g ->
            tv.halko.app.ui.common.ReorderEntry("${g.group.playlist.value}/${g.group.id}", g.group.name, playlistName(g), g.hidden)
        },
        onToggle = { e -> byKey[e.key]?.let(onToggle) },
        onMove = { e, delta -> byKey[e.key]?.let { onMove(it, delta) } },
        onOrder = { keys -> onOrder(keys.mapNotNull(byKey::get)) },
        onBack = onBack,
    )
}

/** "Starting now" prompt for a programme reminder, shown over any screen while Halko is open. */
@Composable
fun ReminderPrompt(reminder: Reminder, channelName: String?, onWatch: () -> Unit, onDismiss: () -> Unit) {
    val watch = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Starting now") },
        text = { Text(listOfNotNull(reminder.title, channelName?.let { "on $it" }).joinToString(" ")) },
        confirmButton = { TextButton(onClick = onWatch, modifier = Modifier.focusRequester(watch)) { Text("Watch") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Dismiss") } },
    )
    LaunchedEffect(reminder) { runCatching { watch.requestFocus() } }
}
