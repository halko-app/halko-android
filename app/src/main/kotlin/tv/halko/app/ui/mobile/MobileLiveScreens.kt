// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamSourceFactory
import tv.halko.app.ui.live.AddPlaylistState
import tv.halko.app.ui.live.accountLine
import tv.halko.app.ui.live.LiveGroup
import tv.halko.app.ui.live.LiveUiState
import tv.halko.app.ui.live.playlistKindLabel
import tv.halko.app.ui.live.progressAt
import tv.halko.app.ui.live.summary

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun MobileLiveTvScreen(
    state: LiveUiState,
    onSelectGroup: (LiveGroup) -> Unit,
    onPlay: (Channel) -> Unit,
    onToggleFavourite: (Channel) -> Unit,
    onAddPlaylist: () -> Unit,
    onChannelGroups: () -> Unit = {},
    onManageChannels: () -> Unit = {},
    onToggleReminder: (Channel, tv.halko.app.core.model.Programme) -> Unit = { _, _ -> },
) {
    if (!state.hasPlaylists) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No playlists yet", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("Add an Xtream Codes account or an M3U playlist.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAddPlaylist) { Text("Add a playlist") }
        }
        return
    }
    val now = System.currentTimeMillis()
    // The list or the guide: the same channels and groups, the guide with what is on later along a timeline.
    var guide by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.groups, key = { it.key }) { group ->
                    FilterChip(selected = group.key == state.selected.key, onClick = { onSelectGroup(group) }, label = { Text(group.title) })
                }
            }
            IconButton(onClick = { guide = !guide }) {
                if (guide) Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Show the channel list")
                else Icon(Icons.Rounded.DateRange, contentDescription = "Show the guide")
            }
            // The pages that arrange channels, one tap from the list rather than deep in Settings.
            var arrange by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { arrange = true }) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Arrange channels")
                }
                androidx.compose.material3.DropdownMenu(expanded = arrange, onDismissRequest = { arrange = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Channel groups") }, onClick = { arrange = false; onChannelGroups() })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Manage channels") }, onClick = { arrange = false; onManageChannels() })
                }
            }
        }
        if (guide) MobileLiveGuide(state, onPlay, onToggleFavourite, onToggleReminder)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = tv.halko.app.ui.common.LocalBottomBarInset.current)) {
            items(state.rows, key = { "${it.channel.playlist.value}/${it.channel.id}" }) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        // The star at the end is the way to a favourite; press and hold stays as a shortcut.
                        .combinedClickable(
                            onClick = { onPlay(row.channel) },
                            onLongClickLabel = if (row.favourite) "Remove from favourites" else "Add to favourites",
                            onLongClick = { onToggleFavourite(row.channel) },
                        )
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        // A dark tile in every theme, so white logos show on a light theme as coloured ones do.
                        Modifier.size(width = 56.dp, height = 36.dp).background(tv.halko.app.ui.theme.HalkoColors.LogoTile, RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(3.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(
                                row.channel.number?.toString()?.takeIf { state.settings.showChannelNumbers },
                                row.channel.name,
                            ).joinToString("  "),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            row.now?.title ?: "No programme information",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        row.now?.let {
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { it.progressAt(now) },
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                // The gold of every other progress bar, as one plain line.
                                color = tv.halko.app.ui.theme.HalkoColors.Primary,
                                trackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                            )
                        }
                    }
                    IconButton(onClick = { onToggleFavourite(row.channel) }) {
                        Icon(
                            if (row.favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (row.favourite) "Remove ${row.channel.name} from favourites" else "Add ${row.channel.name} to favourites",
                            tint = if (row.favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        windowInsets = WindowInsets(0),
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
    )
}

@Composable
fun MobilePlaylistsScreen(
    playlists: List<SourceConfig>,
    status: Map<SourceId, PlaylistStatus>,
    onAdd: (kind: String) -> Unit,
    onRefresh: (SourceId) -> Unit,
    onRemove: (SourceId) -> Unit,
    onBack: () -> Unit,
    pluginKinds: List<Pair<String, String>> = emptyList(),
    onRename: (SourceId, String) -> Unit = { _, _ -> },
    /** How playlists update, under the playlists. */
    updating: List<tv.halko.app.ui.live.SettingRow> = emptyList(),
) {
    var confirm by remember { mutableStateOf<SourceConfig?>(null) }
    var renaming by remember { mutableStateOf<SourceConfig?>(null) }
    var editing by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    editing?.let { row -> row.edit?.let { tv.halko.app.ui.live.SettingTextDialog(row.title, it) { editing = null } } }
    // A setting with several values lists them, the one in use ticked, rather than stepping on each tap.
    var picking by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    picking?.let { row -> SettingPickerSheet(row) { picking = null } }
    var asking by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    asking?.let { row -> SettingConfirmDialog(row) { asking = null } }
    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { BackBar("Playlists", onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onAdd(XtreamSourceFactory.KIND) }, modifier = Modifier.fillMaxWidth()) { Text("Add Xtream Codes") }
                    OutlinedButton(onClick = { onAdd(M3uSourceFactory.KIND) }, modifier = Modifier.fillMaxWidth()) { Text("Add M3U playlist") }
                    pluginKinds.forEach { (kind, name) ->
                        OutlinedButton(onClick = { onAdd(kind) }, modifier = Modifier.fillMaxWidth()) { Text("Add $name") }
                    }
                }
            }
            items(playlists, key = { it.id.value }) { playlist ->
                ListItem(
                    headlineContent = { Text(tv.halko.app.ui.sources.shownName(playlist)) },
                    modifier = Modifier.clickable { renaming = playlist },
                    supportingContent = {
                        val state = status[playlist.id] ?: PlaylistStatus()
                        val account = state.accountLine(remember(status) { System.currentTimeMillis() })
                        Text("${playlistKindLabel(playlist.factoryKind)} · ${state.summary()}" + account?.let { "\n$it" }.orEmpty())
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { onRefresh(playlist.id) }) { Icon(Icons.Rounded.Refresh, contentDescription = "Update") }
                            IconButton(onClick = { confirm = playlist }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove") }
                        }
                    },
                )
                HorizontalDivider()
            }
            if (updating.isNotEmpty()) {
                item {
                    Text(
                        updating.first().section.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                    )
                }
                items(updating, key = { "updating:" + it.key }) { row ->
                    ListItem(
                        headlineContent = { Text(row.title) },
                        supportingContent = row.value.takeIf { it.isNotEmpty() }?.let { v -> { Text(v) } },
                        modifier = Modifier.clickable {
                            when {
                                row.edit != null -> editing = row
                                row.choices != null -> picking = row
                                row.confirm != null -> asking = row
                                else -> row.onClick()
                            }
                        },
                    )
                }
            }
        }
    }
    renaming?.let { playlist ->
        MobileRenameDialog(playlist, onSave = { onRename(playlist.id, it) }, onDismiss = { renaming = null })
    }
    confirm?.let { playlist ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remove ${tv.halko.app.ui.sources.shownName(playlist)}?") },
            text = { Text("Its channels, guide and favourites will be removed.") },
            confirmButton = { TextButton(onClick = { onRemove(playlist.id); confirm = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

/** Saves a form's typed values, leaving out the [secret] fields' keys, which come back empty. */
internal fun formValuesSaver(secret: Set<String>) =
    androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, String>, HashMap<String, String>>(
        save = { values -> HashMap(values.filterKeys { it !in secret }) },
        restore = { saved -> mutableStateMapOf<String, String>().apply { putAll(saved) } },
    )

@Composable
fun MobileAddPlaylistScreen(
    title: String,
    fields: List<ConfigField>,
    state: AddPlaylistState,
    onSubmit: (Map<String, String>) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    submitLabel: String = "Add playlist",
    help: tv.halko.app.provider.SetupHelp? = null,
    /** Offered under the address once the server there says it allows signing in with a code. */
    codeSignIn: tv.halko.app.ui.sources.CodeSignInOffer? = null,
    /** Servers on the home network, to fill in the address. */
    found: List<tv.halko.app.provider.FoundServer> = emptyList(),
) {
    // Kept if Android stops Halko while the viewer is away (copying a password, say); secret fields are never saved.
    val values = androidx.compose.runtime.saveable.rememberSaveable(
        saver = formValuesSaver(fields.filter { it.kind == ConfigField.Kind.SECRET }.mapTo(HashSet()) { it.key }),
    ) { mutableStateMapOf<String, String>() }
    val ready = fields.filter { it.required }.all { !values[it.key].isNullOrBlank() }
    val addressField = fields.firstOrNull { it.kind == ConfigField.Kind.URL }
    val address = addressField?.let { values[it.key] }.orEmpty().trim()
    val codeAllowed = tv.halko.app.ui.sources.codeSignInAllowed(codeSignIn, address) { values.toMap() }
    LaunchedEffect(state) { if (state == AddPlaylistState.Added) onDone() }

    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { BackBar(title, onBack) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            help?.let { item { tv.halko.app.ui.common.SetupHelpSteps(it) } }
            fields.forEach { field ->
                item(key = field.key) {
                    OutlinedTextField(
                        value = values[field.key].orEmpty(),
                        onValueChange = { values[field.key] = it },
                        label = { Text(field.label) },
                        supportingText = field.hint?.let { hint -> { Text(hint) } },
                        singleLine = true,
                        visualTransformation = if (field.kind == ConfigField.Kind.SECRET) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = when (field.kind) {
                                ConfigField.Kind.URL -> KeyboardType.Uri
                                ConfigField.Kind.SECRET -> KeyboardType.Password
                                ConfigField.Kind.NUMBER -> KeyboardType.Number
                                else -> KeyboardType.Text
                            },
                            autoCorrectEnabled = false,
                            // The keyboard's key moves on to the next field; the last one closes the keyboard.
                            imeAction = if (field == fields.last()) ImeAction.Done else ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Under the address, so they never move it, and only until there is one.
                if (field == addressField && address.isEmpty() && found.isNotEmpty()) {
                    item(key = "found") {
                        Column {
                            Text(tv.halko.app.ui.sources.FOUND_SERVERS_TITLE, style = MaterialTheme.typography.titleSmall)
                            found.forEach { server ->
                                ListItem(
                                    headlineContent = { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text(tv.halko.app.ui.sources.shownAddress(server)) },
                                    modifier = Modifier.clickable(onClickLabel = "Use this server") { values[field.key] = server.address.trimEnd('/') },
                                )
                            }
                        }
                    }
                }
                if (field == addressField && codeSignIn != null && codeAllowed != null) {
                    item(key = "code-sign-in") { MobileCodeSignInOffer(codeSignIn, codeAllowed, address) }
                }
            }
            item {
                Button(
                    onClick = { onSubmit(values.toMap()) },
                    enabled = ready && state != AddPlaylistState.Checking,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state == AddPlaylistState.Checking) "Checking…" else submitLabel) }
                if (state is AddPlaylistState.Failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Under a server's address: the button to sign in with a code, or a short note that the server has it off. */
@Composable
private fun MobileCodeSignInOffer(offer: tv.halko.app.ui.sources.CodeSignInOffer, allowed: Boolean, address: String) {
    if (!allowed) {
        Text(offer.offNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column {
        // Not a stop for the keyboard's Next, which goes from the address to the next field; a tap still opens it.
        androidx.compose.material3.OutlinedButton(onClick = { offer.onStart(address) }, modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }) {
            Text(tv.halko.app.ui.sources.CodeSignInOffer.LABEL)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            tv.halko.app.ui.sources.CodeSignInOffer.DETAIL,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * On the phone, a setting that is only on or off (or shown or hidden) is drawn as a switch: true or false for those,
 * null for a row with other values, a sub-page or a text field, which keeps its value as text.
 */
internal fun switchState(row: tv.halko.app.ui.live.SettingRow): Boolean? =
    if (row.children != null || row.edit != null || row.choices != null || row.confirm != null || row.opens) null
    else when (row.value) {
        "On", "Shown" -> true
        "Off", "Hidden" -> false
        else -> null
    }

/** Asks [row]'s question before it acts; Cancel leaves everything as it was. */
@Composable
private fun SettingConfirmDialog(row: tv.halko.app.ui.live.SettingRow, onDone: () -> Unit) {
    val ask = row.confirm ?: return
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(ask.question) },
        text = { Text(ask.detail) },
        confirmButton = { TextButton(onClick = { onDone(); row.onClick() }) { Text(ask.action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingPickerSheet(row: tv.halko.app.ui.live.SettingRow, onDone: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDone) {
        Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        androidx.compose.foundation.lazy.LazyColumn {
            items(row.choices.orEmpty().size) { i ->
                val choice = row.choices.orEmpty()[i]
                ListItem(
                    headlineContent = { Text(choice.label) },
                    trailingContent = {
                        if (choice.chosen) Icon(androidx.compose.material.icons.Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier.selectable(selected = choice.chosen, role = androidx.compose.ui.semantics.Role.RadioButton) {
                        choice.pick()
                        onDone()
                    },
                )
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun MobileLiveSettingsScreen(
    rows: List<tv.halko.app.ui.live.SettingRow>,
    onBack: () -> Unit,
    title: String = "Live TV & guide",
    /** Shown above the rows (top level only). */
    header: (@Composable () -> Unit)? = null,
    /** Shown under the rows (top level only). */
    footer: (@Composable () -> Unit)? = null,
    /** Groups to open first, by key, outermost first (a list's page, from its menu on Home). */
    initialPath: List<String> = emptyList(),
    /** A search box above a long list of choices (Country); it filters the rows by title. */
    searchable: Boolean = false,
) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    editing?.let { row -> row.edit?.let { tv.halko.app.ui.live.SettingTextDialog(row.title, it) { editing = null } } }
    // A setting with several values lists them, the one in use ticked, rather than stepping on each tap.
    var picking by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    picking?.let { row -> SettingPickerSheet(row) { picking = null } }
    var asking by remember { mutableStateOf<tv.halko.app.ui.live.SettingRow?>(null) }
    asking?.let { row -> SettingConfirmDialog(row) { asking = null } }
    // Group rows open their rows in place; Back (or the bar's arrow) closes the innermost.
    var path by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialPath.joinToString("\n")) }
    val opened = tv.halko.app.ui.live.openedGroups(rows, path.split('\n').filter { it.isNotEmpty() })
    val group = opened.lastOrNull()
    val all = group?.children ?: rows
    val shown = if (searchable && query.isNotBlank()) all.filter { it.title.contains(query.trim(), ignoreCase = true) } else all
    fun leave() { path = opened.dropLast(1).joinToString("\n") { it.key } }
    androidx.activity.compose.BackHandler(enabled = group != null) { leave() }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { BackBar(group?.title ?: title) { if (group != null) leave() else onBack() } },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (group == null) header?.let { item(key = "header") { it() } }
            if (searchable) item(key = "search") {
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            // Rows that carry a picture (themes) are cards, two to a line; tap one to choose it.
            val cards = shown.isNotEmpty() && shown.all { it.preview != null }
            if (cards) {
                items(shown.chunked(2), key = { pair -> "$path:cards:${pair.first().key}" }) { pair ->
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { row -> ChoiceCard(row, Modifier.weight(1f)) { row.onClick(); if (row.back) leave() } }
                        if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    }
                }
            }
            items(if (cards) 0 else shown.size, key = { i -> "$path:$i:${shown[i].key}" }) { i ->
                val row = shown[i]
                row.section?.takeIf { it != shown.getOrNull(i - 1)?.section }?.let { heading ->
                    Text(
                        heading,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                val on = switchState(row)
                val shownValue = if (row.children != null || row.opens) "${row.value}  ›".trim() else row.value
                val below = on == null && valueBelowTitle(androidx.compose.ui.platform.LocalDensity.current.fontScale, shownValue)
                ListItem(
                    headlineContent = { Text(row.title) },
                    // The line under the title says what the value means, as on the TV; with large text the value
                    // goes there too, so it never squeezes the title into a column of letters.
                    supportingContent = if (below || row.detail != null) {
                        {
                            Column {
                                if (below) Text(shownValue, color = MaterialTheme.colorScheme.primary)
                                row.detail?.let { d -> Text(d, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    } else {
                        null
                    },
                    leadingContent = row.sample,
                    trailingContent = {
                        // The row is the switch: a tap anywhere on it flips the value, as the TV's press does.
                        if (on != null) androidx.compose.material3.Switch(checked = on, onCheckedChange = null)
                        else if (!below) Text(shownValue, color = MaterialTheme.colorScheme.primary)
                    },
                    modifier = on?.let { checked ->
                        Modifier.toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch) {
                            row.onClick()
                            if (row.back) leave()
                        }
                    } ?: Modifier.clickable {
                        when {
                            row.children != null -> path = (opened + row).joinToString("\n") { it.key }
                            row.edit != null -> editing = row
                            row.choices != null -> picking = row
                            row.confirm != null -> asking = row
                            else -> {
                                row.onClick()
                                if (row.back) leave()
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
            if (group == null) footer?.let { item(key = "footer") { it() } }
            // An open group's note explains its choices, under its rows.
            group?.note?.let { note ->
                item(key = "note:$path") {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}


/** A choice drawn as a card: its picture, its name and a line about it. The one in use has a purple edge and a tick. */
@Composable
private fun ChoiceCard(row: tv.halko.app.ui.live.SettingRow, modifier: Modifier, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val edge = if (row.chosen) tv.halko.app.ui.theme.HalkoColors.Accent else tv.halko.app.ui.theme.HalkoColors.Border
    androidx.compose.foundation.layout.Column(
        modifier
            .clip(shape)
            .border(if (row.chosen) 2.dp else 1.dp, edge, shape)
            .background(tv.halko.app.ui.theme.HalkoColors.Surface)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        (row.cardPreview ?: row.preview)?.invoke()
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(row.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (row.chosen) Icon(Icons.Rounded.Check, contentDescription = "Current", tint = tv.halko.app.ui.theme.HalkoColors.Accent, modifier = Modifier.size(18.dp))
        }
        row.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** The text size from which a settings row shows its value under the title rather than beside it. */
internal const val VALUE_BELOW_FROM_SCALE = 1.5f

/** Whether a settings row's [value] goes under its title: with large system text, where beside it would crowd the title. */
internal fun valueBelowTitle(fontScale: Float, value: String): Boolean = fontScale >= VALUE_BELOW_FROM_SCALE && value.isNotEmpty()
