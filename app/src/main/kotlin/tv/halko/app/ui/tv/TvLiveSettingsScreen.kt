// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.SettingTextDialog
import tv.halko.app.ui.live.openedGroups
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.ListItem

/**
 * A settings page of rows: each press cycles a value, opens an editor, or opens a group of related rows as a
 * sub-page (Back returns to the group's row).
 */
@Composable
fun TvLiveSettingsScreen(
    rows: List<SettingRow>,
    title: String = "Live TV & guide",
    /** Shown under the title, above the rows (top level only). */
    header: (@Composable () -> Unit)? = null,
    /** Shown under the rows (top level only). */
    footer: (@Composable () -> Unit)? = null,
    /** Groups to open first, by key, outermost first (a list's page, from its menu on Home). */
    initialPath: List<String> = emptyList(),
    /** The row (by key) that has focus when the page opens; the first row by default. */
    startAt: String? = null,
) {
    var editing by remember { mutableStateOf<SettingRow?>(null) }
    editing?.let { row -> row.edit?.let { SettingTextDialog(row.title, it) { editing = null } } }

    // The open groups' keys, one per line, so their rows are always read from the latest [rows].
    var path by rememberSaveable { mutableStateOf(initialPath.joinToString("\n")) }
    val keys = path.split('\n').filter { it.isNotEmpty() }
    val opened = openedGroups(rows, keys)
    val group = opened.lastOrNull()
    val shown = group?.children ?: rows
    var focusIndex by rememberSaveable { mutableIntStateOf(rows.indexOfFirst { it.key == startAt }.coerceAtLeast(0)) }
    val target = remember { FocusRequester() }
    val listState = rememberLazyListState()
    fun leave() {
        val above = opened.dropLast(1)
        val level = above.lastOrNull()?.children ?: rows
        focusIndex = level.indexOfFirst { it.key == group?.key }.coerceAtLeast(0)
        path = above.joinToString("\n") { it.key }
    }
    // A group went away (a server, playlist or list removed from its own page): back to what's left.
    LaunchedEffect(path, opened.size) {
        if (opened.size < keys.size) {
            focusIndex = 0
            path = opened.joinToString("\n") { it.key }
        }
    }
    BackHandler(enabled = group != null) { leave() }

    val before = 1 + if (group == null && header != null) 1 else 0 // the title and the header come before the rows
    // A group whose rows carry a picture (themes) shows the focused row's picture beside the list.
    val withPreview = shown.any { it.preview != null }
    var previewRow by remember { mutableStateOf<SettingRow?>(null) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    if (withPreview) {
        val row = previewRow?.takeIf { r -> shown.any { it.key == r.key } } ?: shown.firstOrNull { it.chosen } ?: shown.first()
        androidx.compose.foundation.layout.Column(
            Modifier.align(Alignment.TopEnd).padding(top = TvSafeVertical + 64.dp, end = TvSafeHorizontal).width(300.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            row.preview?.invoke()
            Text(row.title, style = MaterialTheme.typography.titleMedium)
            row.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("OK applies it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    LazyColumn(
        Modifier.fillMaxHeight().widthIn(max = if (withPreview) 600.dp else 760.dp).fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "title") { TvPageTitle((listOf(title) + opened.map { it.title }).joinToString(" › ")) }
        if (group == null) header?.let { item(key = "header") { it() } }
        itemsIndexed(shown, key = { i, row -> "$path:$i:${row.key}" }) { index, row ->
            row.section?.takeIf { it != shown.getOrNull(index - 1)?.section }?.let { heading ->
                Text(
                    heading,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = if (index == 0) 4.dp else 14.dp, bottom = 4.dp),
                )
            }
            // Dense rows: the setting on the left, its value on the right in the accent colour.
            ListItem(
                dense = true,
                selected = false,
                onClick = {
                    when {
                        row.children != null -> {
                            focusIndex = 0
                            path = (opened + row).joinToString("\n") { it.key }
                        }
                        row.edit != null -> editing = row
                        else -> {
                            row.onClick()
                            if (row.back) leave()
                        }
                    }
                },
                headlineContent = { Text(row.title, style = MaterialTheme.typography.labelLarge) },
                supportingContent = row.detail?.let { detail -> { Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1) } },
                leadingContent = row.sample?.let { sample -> { androidx.compose.foundation.layout.Box(Modifier.widthIn(min = 56.dp), contentAlignment = Alignment.CenterStart) { sample() } } },
                trailingContent = {
                    Text(
                        if (row.children != null) listOf(row.value, "›").filter { it.isNotEmpty() }.joinToString("  ") else row.value,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        // A theme whose focused row is a solid fill (Strong, Paper, Amethyst) shows the value in the row's
                        // own text colour; on a lifted row (Ivory, Gilt…) the value stays purple.
                        color = androidx.tv.material3.LocalContentColor.current.let { c ->
                            val solid = c == HalkoColors.OnFocusContainer && c != HalkoColors.OnBackground
                            if (solid) c else MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                    )
                },
                modifier = (if (index == focusIndex) Modifier.focusRequester(target) else Modifier)
                    .onFocusChanged { if (it.isFocused && row.preview != null) previewRow = row }
                    .rememberFocus("setting:$path:${row.key}"),
            )
        }
        if (group == null) footer?.let { item(key = "footer") { it() } }
        group?.note?.let { note -> item(key = "note:$path") { TvPageNote(note, Modifier.padding(top = 8.dp)) } }
    }
    }
    // On opening the page, entering a group and coming back out of one: focus the right row.
    LaunchedEffect(path) {
        if (focusIndex > 0) listState.scrollToItem((before + focusIndex - 2).coerceAtLeast(0))
        withFrameNanos { }
        runCatching { target.requestFocus() }
    }
}
